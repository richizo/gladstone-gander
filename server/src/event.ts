export const banks = ["Itaú", "Pan", "Neon", "C6", "PicPay"] as const;

export type BankEvent = {
  id: string;
  kind: "card_purchase" | "wallet_purchase" | "pix_sent";
  bank: (typeof banks)[number];
  amountCents: number;
  counterparty: string;
  installments: number;
  /** Hora local de São Paulo, como o aparelho leu: AAAA-MM-DDTHH:mm. */
  at: string;
};

const fields = ["id", "kind", "bank", "amountCents", "counterparty", "installments", "at"];

// segunda barreira: o app já tira CPF e CNPJ do nome
// qualquer coisa que não seja letra nem número conta como separador
const longNumber = /\d(?:[^\p{L}\p{N}]*\d){10,}/gu;
const maskedSpaced = /[*•Xx]{3}(?:[^\p{L}\p{N}*•]*\d{3}){2}[^\p{L}\p{N}*•]*[*•Xx]{2}/gu;
const maskedId = /[0-9*•Xx][0-9*•Xx./-]{9,}/g;
const cardTail = /[*•]{2,} ?\d{4}/g;

// NFKC desfaz dígitos de largura total e espaços especiais antes da busca; o começo não pode virar fórmula na planilha
const cleanName = (name: string) =>
  name
    .normalize("NFKC")
    .replace(/\s+/g, " ")
    .replace(/\p{C}/gu, "")
    .replace(longNumber, "")
    .replace(maskedSpaced, "")
    .replace(maskedId, "")
    .replace(cardTail, "")
    .replace(/ {2,}/g, " ")
    .replace(/^[ .=+@-]+|[ .-]+$/g, "");

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const isInt = (value: unknown, min: number, max: number): value is number =>
  Number.isInteger(value) && (value as number) >= min && (value as number) <= max;

function isLocalTime(value: unknown): value is string {
  if (typeof value !== "string" || !/^20\d\d-\d\d-\d\dT\d\d:\d\d$/.test(value)) return false;
  const date = new Date(`${value}Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(value);
}

/** Campo a mais é recusado para o texto do aviso não chegar ao banco por engano. */
export function parseEvent(input: unknown): BankEvent | null {
  if (typeof input !== "object" || input === null || Array.isArray(input)) return null;
  if (Object.keys(input).some((key) => !fields.includes(key))) return null;
  const { id, kind, bank, amountCents, counterparty, installments, at } = input as Record<string, unknown>;
  if (typeof id !== "string" || !uuid.test(id)) return null;
  if (kind !== "card_purchase" && kind !== "wallet_purchase" && kind !== "pix_sent") return null;
  if (!banks.includes(bank as BankEvent["bank"])) return null;
  if (!isInt(amountCents, 1, 1_000_000_000)) return null;
  if (!isInt(installments, 1, kind === "card_purchase" ? 99 : 1)) return null;
  if (typeof counterparty !== "string" || counterparty.length > 80) return null;
  if (!isLocalTime(at)) return null;
  return {
    id: id.toLowerCase(),
    kind,
    bank: bank as BankEvent["bank"],
    amountCents,
    counterparty: cleanName(counterparty),
    installments,
    at,
  };
}
