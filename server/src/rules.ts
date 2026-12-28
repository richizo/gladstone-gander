import type { BankEvent } from "./event.ts";
import type { StoredEvent } from "./store.ts";

export const months = ["Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez"] as const;
const SHEET_YEAR = 2027;

export type Entry = {
  month: (typeof months)[number];
  year: number;
  description: string;
  category: string;
  card: string;
  amountCents: number;
  installment: string;
  review: boolean;
  reasons: string[];
  launch: boolean;
  eventIds: string[];
};

const minutes = (event: BankEvent) => Date.parse(`${event.at}Z`) / 60_000;

const isPixCharge = (event: BankEvent) => event.kind === "card_purchase" && /^pix\b/i.test(event.counterparty);

/** Pix no crédito: cobrança "PIX …" no cartão com um Pix um pouco menor, do mesmo banco e quase na mesma hora. */
function pixCandidates(purchase: StoredEvent, pool: StoredEvent[]) {
  if (purchase.unreadable || !isPixCharge(purchase)) return [];
  return pool
    .filter(
      (pix) =>
        !pix.unreadable &&
        pix.bank === purchase.bank &&
        pix.amountCents <= purchase.amountCents &&
        purchase.amountCents * 10 <= pix.amountCents * 11 &&
        Math.abs(minutes(pix) - minutes(purchase)) <= 10,
    )
    .sort(
      (a, b) =>
        b.amountCents - a.amountCents ||
        Math.abs(minutes(a) - minutes(purchase)) - Math.abs(minutes(b) - minutes(purchase)),
    );
}

/** O Wallet e o app do banco avisam a mesma compra, e qualquer um dos dois pode estar desligado. */
function walletPairs(sorted: StoredEvent[]) {
  const unused = sorted.filter((e) => e.kind === "wallet_purchase" && !e.unreadable);
  const pairs = new Map<StoredEvent, StoredEvent>();
  for (const purchase of sorted.filter((e) => e.kind === "card_purchase" && !e.unreadable)) {
    // o mais antigo, não o mais próximo: assim o número de pares é o maior possível
    const index = unused.findIndex(
      (w) => w.bank === purchase.bank && w.amountCents === purchase.amountCents && Math.abs(minutes(w) - minutes(purchase)) <= 5,
    );
    if (index >= 0) pairs.set(purchase, unused.splice(index, 1)[0]!);
  }
  return pairs;
}

/** Calculado do zero a cada leitura, assim a ordem de chegada dos avisos não muda o resultado. */
export function entries(events: StoredEvent[]): Entry[] {
  const sorted = [...events].sort((a, b) => a.at.localeCompare(b.at) || a.id.localeCompare(b.id));
  const unpaired = sorted.filter((e) => e.kind === "pix_sent");
  const paired = new Map<StoredEvent, { pix: StoredEvent; ambiguous: boolean }>();
  for (const purchase of sorted.filter((e) => e.kind === "card_purchase")) {
    const [pix, ...others] = pixCandidates(purchase, unpaired);
    if (!pix) continue;
    unpaired.splice(unpaired.indexOf(pix), 1);
    paired.set(purchase, { pix, ambiguous: others.length > 0 });
  }
  const wallets = walletPairs(sorted);
  const used = new Set([...[...paired.values()].map((p) => p.pix), ...wallets.values()]);
  const joined = new Set([...wallets.keys(), ...wallets.values()]);
  const otherSource = (event: StoredEvent) =>
    event.kind !== "pix_sent" &&
    !joined.has(event) &&
    sorted.some(
      (o) =>
        o.kind !== "pix_sent" &&
        o.kind !== event.kind &&
        !joined.has(o) &&
        o.bank === event.bank &&
        o.amountCents === event.amountCents &&
        Math.abs(minutes(o) - minutes(event)) <= 30,
    );
  const kept = sorted.filter((e) => !used.has(e));

  return kept.flatMap((event: StoredEvent) => {
    const match = paired.get(event);
    const wallet = wallets.get(event);
    const fromBalance = event.kind === "pix_sent";
    // compara também com o que já foi juntado, para o aviso repetido de um Pix não virar gasto calado
    let repeated = false;
    for (let i = sorted.indexOf(event) - 1; i >= 0 && !repeated; i--) {
      const other = sorted[i]!;
      if (minutes(event) - minutes(other) >= 5) break;
      repeated = other.kind === event.kind && other.bank === event.bank && other.amountCents === event.amountCents;
    }
    const reasons = [
      "sem regra de categoria",
      ...(event.unreadable ? ["registro ilegível ou alterado no banco"] : []),
      ...(!event.unreadable && sorted.some((o) => o.unreadable && o.bank === event.bank && Math.abs(minutes(o) - minutes(event)) <= 30)
        ? ["há registro ilegível por perto"]
        : []),
      ...(event.counterparty ? [] : ["aviso sem destinatário"]),
      ...(repeated ? ["possível aviso repetido"] : []),
      ...(match ? ["Pix no crédito: juntou cobrança e Pix"] : []),
      ...(!match && isPixCharge(event) ? ["cobrança de Pix sem o aviso do Pix"] : []),
      ...(fromBalance && sorted.some((o) => isPixCharge(o) && o.bank === event.bank && Math.abs(minutes(o) - minutes(event)) <= 30)
        ? ["pode ser o Pix de uma cobrança no cartão"]
        : []),
      ...(otherSource(event) ? ["pode ser a mesma compra avisada pelo Wallet"] : []),
      ...(match?.ambiguous ? ["mais de um Pix possível"] : []),
      ...(wallet ? ["juntou Wallet e app do banco"] : []),
      ...(event.kind === "wallet_purchase" ? ["só o aviso do Wallet: conferir parcelas"] : []),
    ];

    const year = Number(event.at.slice(0, 4));
    const month = Number(event.at.slice(5, 7)) - 1;
    // fatura fecha no dia 30: o dia 31 já é da seguinte
    const first = fromBalance ? month : month + (Number(event.at.slice(8, 10)) === 31 ? 2 : 1);
    // linha adulterada não decide quantas linhas criar
    const installments = event.unreadable ? 1 : event.installments;
    const share = Math.floor(event.amountCents / installments);

    return Array.from({ length: installments }, (_, i) => {
      const target = year * 12 + first + i;
      const entryYear = Math.floor(target / 12);
      const launch = entryYear === SHEET_YEAR && !event.unreadable;
      return {
        month: months[target % 12]!,
        year: entryYear,
        description: event.counterparty || wallet?.counterparty || `${fromBalance ? "Pix" : "Compra"} ${event.bank}`,
        category: "Outros",
        card: fromBalance ? "Saldo" : event.bank === "PicPay" ? "Picpay" : event.bank,
        amountCents: share + (i === 0 ? event.amountCents - share * installments : 0),
        installment: `${i + 1}/${installments}`,
        review: true,
        reasons: entryYear === SHEET_YEAR ? reasons : [...reasons, `fora de ${SHEET_YEAR}: não lançar`],
        launch,
        eventIds: [event.id, ...(match ? [match.pix.id] : []), ...(wallet ? [wallet.id] : [])],
      };
    });
  });
}
