// Envia eventos inventados e mostra o que o servidor lançaria.
import { PGlite } from "@electric-sql/pglite";
import { createApp } from "./src/app.ts";
import type { BankEvent } from "./src/event.ts";
import { createStore } from "./src/store.ts";

const db = new PGlite();
const token = crypto.randomUUID() + crypto.randomUUID();
const reader = crypto.randomUUID() + crypto.randomUUID();
const app = createApp({
  store: await createStore(async (text, params) => (await db.query(text, params)).rows as Record<string, unknown>[]),
  writeTokens: [token],
  readTokens: [reader],
  log: console.log,
});
const call = (path: string, body?: BankEvent) =>
  app(new Request(`http://local${path}`, { method: body ? "POST" : "GET", headers: { authorization: `Bearer ${body ? token : reader}` }, body: body && JSON.stringify(body) }));

const event = (id: string, kind: BankEvent["kind"], bank: BankEvent["bank"], amountCents: number, counterparty: string, at: string, installments = 1): BankEvent => ({ id: `00000000-0000-4000-8000-${id.padStart(12, "0")}`, kind, bank, amountCents, counterparty, at, installments });

for (const item of [
  event("1", "card_purchase", "Itaú", 5990, "PADARIA EXEMPLO", "2027-03-10T09:00"),
  event("2", "card_purchase", "Itaú", 30000, "LOJA EXEMPLO", "2027-03-10T12:00", 3),
  event("3", "card_purchase", "Itaú", 10340, "PIX Sobrenome", "2027-03-10T15:00"),
  event("4", "pix_sent", "Itaú", 10000, "Nome", "2027-03-10T15:01"),
  event("5", "pix_sent", "Pan", 7500, "Maria de Exemplo", "2027-03-11T10:00"),
  event("6", "pix_sent", "Neon", 20000, "", "2027-03-11T11:00"),
  event("7", "card_purchase", "Itaú", 4000, "MERCADO", "2027-03-31T18:00"),
  event("7", "card_purchase", "Itaú", 4000, "MERCADO", "2027-03-31T18:00"),
]) {
  await call("/events", item);
}

const rows = (await (await call("/entries")).json()) as any[];
console.table(
  rows.map((e) => ({
    mês: `${e.month}/${e.year}`,
    descrição: e.description,
    cartão: e.card,
    valor: (e.amountCents / 100).toFixed(2),
    parcela: e.installment,
    lança: e.launch,
    motivos: e.reasons.filter((r: string) => r !== "sem regra de categoria").join("; "),
  })),
);
