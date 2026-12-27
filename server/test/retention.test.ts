import { PGlite } from "@electric-sql/pglite";
import { beforeEach, describe, expect, test } from "bun:test";
import { purge, retentionMonths } from "../src/retention.ts";
import type { Query } from "../src/store.ts";

const db = new PGlite();
const query: Query = async (text, params) => (await db.query(text, params)).rows as Record<string, unknown>[];
const schema = await Bun.file(new URL("../src/schema.sql", import.meta.url)).text();
const now = new Date("2028-02-15T12:00:00Z");

beforeEach(async () => {
  await db.query("drop table if exists events");
  await db.exec(schema);
});

const add = (id: string, at: string, installments = 1, kind = "card_purchase", bank = "Itaú") =>
  query("insert into events (id, device, kind, bank, amount_cents, counterparty, installments, at) values ($1, 'c', $2, $3, 1, 'x', $4, $5)", [id, kind, bank, installments, at]);
const ids = async () => (await query("select id from events order by id")).map((row) => row.id);

describe("prazo", () => {
  test("o padrão é 13 meses", () => {
    expect(retentionMonths(undefined)).toBe(13);
  });

  test("aceita outro valor", () => {
    expect(retentionMonths("24")).toBe(24);
  });

  test.each(["", "0", "-1", "1.5", "13 meses", "121", " "])("configuração inválida (%j) falha em vez de apagar", (value) => {
    expect(() => retentionMonths(value)).toThrow();
  });
});

describe("usuários do banco", () => {
  test("a limpeza funciona só com as colunas concedidas", async () => {
    await db.query("drop role if exists gander_cleanup");
    await db.query("create role gander_cleanup");
    await db.query("grant select (id, kind, bank, at, installments), delete on events to gander_cleanup");
    await add("velho", "2020-01-01T00:00");
    await db.query("set role gander_cleanup");
    try {
      await expect(query("select counterparty from events")).rejects.toThrow();
      expect(await purge(query, 13, now)).toBe(1);
    } finally {
      await db.query("reset role");
      await db.query("drop table events");
      await db.query("drop role gander_cleanup");
    }
  });
});

describe("limpeza", () => {
  test("apaga só o que passou do prazo", async () => {
    await add("velho", "2027-01-15T11:59");
    await add("limite", "2027-01-15T12:00");
    await add("novo", "2027-06-01T00:00");
    expect(await purge(query, 13, now)).toBe(1);
    expect(await ids()).toEqual(["limite", "novo"]);
  });

  test("compra parcelada conta o prazo a partir da última parcela", async () => {
    await add("parcelada", "2026-12-20T10:00", 12);
    await add("avista", "2026-12-20T10:00");
    await purge(query, 13, now);
    expect(await ids()).toEqual(["parcelada"]);
  });

  // Pix no crédito são dois eventos: apagar só um deixaria um gasto falso
  test("cobrança parcelada e o Pix dela saem juntos", async () => {
    await add("cobranca", "2026-12-20T15:00", 12);
    await add("pix", "2026-12-20T15:01", 1, "pix_sent");
    expect(await purge(query, 13, now)).toBe(0);
    // a última parcela é de nov/2027: com 1 mês de prazo, o par vence junto em dez/2027
    expect(await purge(query, 1, new Date("2027-12-01T00:00:00Z"))).toBe(0);
    expect(await purge(query, 1, now)).toBe(2);
  });

  test("o prazo que vence entre os dois avisos não separa o par", async () => {
    await add("cobranca", "2027-01-15T11:59");
    await add("pix", "2027-01-15T12:01", 1, "pix_sent");
    expect(await purge(query, 13, now)).toBe(0);
  });

  test("Pix de outro banco não é segurado pela cobrança", async () => {
    await add("cobranca", "2026-12-20T15:00", 12);
    await add("pix", "2026-12-20T15:01", 1, "pix_sent", "Pan");
    await purge(query, 13, now);
    expect(await ids()).toEqual(["cobranca"]);
  });

  test("respeita o prazo configurado", async () => {
    await add("velho", "2027-01-01T00:00");
    expect(await purge(query, 24, now)).toBe(0);
    expect(await purge(query, 12, now)).toBe(1);
  });

  test("prazo inválido não apaga nada", async () => {
    await add("velho", "2020-01-01T00:00");
    await expect(purge(query, 0, now)).rejects.toThrow();
    await expect(purge(query, Number.NaN, now)).rejects.toThrow();
    expect(await ids()).toEqual(["velho"]);
  });
});
