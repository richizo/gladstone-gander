import type { BankEvent } from "./event.ts";
import type { NameCipher } from "./security.ts";

/** O PGlite dos testes e a Neon (`(text, params) => sql.query(text, params)`) cabem nesta assinatura. */
export type Query = (text: string, params?: unknown[]) => Promise<Record<string, unknown>[]>;

export type StoredEvent = BankEvent & { unreadable?: boolean };

export type Store = {
  insert(event: BankEvent, device: string): Promise<"inserted" | "same" | "conflict">;
  /** Só o que pode se juntar ou se repetir com o evento: ler tudo a cada envio estoura o limite de CPU. */
  near(event: BankEvent): Promise<StoredEvent[]>;
  all(): Promise<StoredEvent[]>;
};

const columns = `id, device, kind, bank, amount_cents as "amountCents", counterparty, installments, at`;

const context = (row: Record<string, unknown>) =>
  JSON.stringify([row.id, row.device, row.kind, row.bank, row.amountCents, row.installments, row.at]);

const shift = (at: string, minutes: number) => new Date(Date.parse(`${at}Z`) + minutes * 60_000).toISOString().slice(0, 16);

export function createStore(query: Query, cipher: NameCipher): Store {
  // uma linha ruim é sinalizada; não pode derrubar a leitura nem os envios seguintes
  async function open(row: Record<string, unknown>): Promise<StoredEvent> {
    const { device, ...event } = row;
    try {
      return { ...event, counterparty: await cipher.open(String(row.counterparty), context(row)) } as StoredEvent;
    } catch {
      return { ...event, counterparty: "(nome ilegível)", unreadable: true } as StoredEvent;
    }
  }
  const select = async (where: string, params: unknown[]) =>
    Promise.all((await query(`select ${columns} from events ${where}`, params)).map(open));

  return {
    async insert(event, device) {
      const sealed = await cipher.seal(event.counterparty, context({ ...event, device }));
      const created = await query(
        `insert into events (id, device, kind, bank, amount_cents, counterparty, installments, at)
         values ($1, $2, $3, $4, $5, $6, $7, $8) on conflict (id) do nothing returning id`,
        [event.id, device, event.kind, event.bank, event.amountCents, sealed, event.installments, event.at],
      );
      if (created.length > 0) return "inserted";
      const [stored] = await select("where id = $1", [event.id]);
      const same = stored && Object.entries(event).every(([key, value]) => stored[key as keyof BankEvent] === value);
      return same ? "same" : "conflict";
    },
    near: (event) => select("where at between $1 and $2", [shift(event.at, -60), shift(event.at, 60)]),
    all: () => select("", []),
  };
}
