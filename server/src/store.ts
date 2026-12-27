import type { BankEvent } from "./event.ts";

/** O PGlite dos testes e o driver da Neon cabem nesta assinatura. */
export type Query = (text: string, params?: unknown[]) => Promise<Record<string, unknown>[]>;

export type Store = {
  insert(event: BankEvent): Promise<"inserted" | "same" | "conflict">;
  all(): Promise<BankEvent[]>;
};

const columns = `id, kind, bank, amount_cents as "amountCents", counterparty, installments, at`;

export async function createStore(query: Query): Promise<Store> {
  await query(`create table if not exists events (
    id text primary key,
    kind text not null,
    bank text not null,
    amount_cents integer not null,
    counterparty text not null,
    installments integer not null,
    at text not null,
    received_at timestamptz not null default now()
  )`);
  return {
    async insert(event) {
      const values = [event.id, event.kind, event.bank, event.amountCents, event.counterparty, event.installments, event.at];
      const created = await query(
        `insert into events (id, kind, bank, amount_cents, counterparty, installments, at)
         values ($1, $2, $3, $4, $5, $6, $7) on conflict (id) do nothing returning id`,
        values,
      );
      if (created.length > 0) return "inserted";
      const [stored] = await query(`select ${columns} from events where id = $1`, [event.id]);
      const same = stored && Object.entries(event).every(([key, value]) => stored[key] === value);
      return same ? "same" : "conflict";
    },
    async all() {
      return (await query(`select ${columns} from events`)) as unknown as BankEvent[];
    },
  };
}
