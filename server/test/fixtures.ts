import type { BankEvent } from "../src/event.ts";

let next = 0;

export const uid = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

export function card(over: Partial<BankEvent> = {}): BankEvent {
  return {
    id: uid(next++),
    kind: "card_purchase",
    bank: "Itaú",
    amountCents: 5000,
    counterparty: "LOJA",
    installments: 1,
    at: "2027-03-10T10:00",
    ...over,
  };
}

export function pix(over: Partial<BankEvent> = {}): BankEvent {
  return card({ id: uid(next++), kind: "pix_sent", counterparty: "Fulano", ...over });
}

export function wallet(over: Partial<BankEvent> = {}): BankEvent {
  return card({ id: uid(next++), kind: "wallet_purchase", bank: "Pan", counterparty: "MERCADO", ...over });
}
