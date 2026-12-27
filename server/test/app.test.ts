import { PGlite } from "@electric-sql/pglite";
import { beforeEach, describe, expect, test } from "bun:test";
import { createApp } from "../src/app.ts";
import { createStore, type Query } from "../src/store.ts";
import { card, uid } from "./fixtures.ts";

const token = "token-de-teste-0123456789abcdef0123";
const reader = "token-de-leitura-0123456789abcdef01";
let app: (request: Request) => Promise<Response>;
let logs: string[];

// um banco só para a suíte: criar um PGlite por teste passa perto do limite de tempo
const db = new PGlite();

beforeEach(async () => {
  await db.query("drop table if exists events");
  const query: Query = async (text, params) => (await db.query(text, params)).rows as Record<string, unknown>[];
  logs = [];
  app = createApp({ store: await createStore(query), writeTokens: [token], readTokens: [reader], log: (line) => logs.push(line) });
});

const post = (body: unknown, auth = `Bearer ${token}`) =>
  app(new Request("http://x/events", { method: "POST", headers: { authorization: auth }, body: typeof body === "string" ? body : JSON.stringify(body) }));
const get = (path: string, auth = `Bearer ${reader}`) => app(new Request(`http://x${path}`, { headers: { authorization: auth } }));
const list = async () => (await (await get("/entries")).json()) as any[];

describe("acesso", () => {
  test("sem token certo não lê nem grava", async () => {
    expect((await post(card(), "Bearer errado")).status).toBe(401);
    expect((await post(card(), "")).status).toBe(401);
    expect((await app(new Request("http://x/entries"))).status).toBe(401);
    expect(await list()).toEqual([]);
  });

  test("o token do aparelho não lê e o de leitura não grava", async () => {
    expect((await get("/entries", `Bearer ${token}`)).status).toBe(401);
    expect((await post(card(), `Bearer ${reader}`)).status).toBe(401);
  });

  test("a leitura não pode ficar em cache", async () => {
    expect((await get("/entries")).headers.get("cache-control")).toBe("no-store");
  });

  test("recusa e falha do banco entram no log sem conteúdo", async () => {
    await post(card({ amountCents: 0, counterparty: "Nome Secreto" }));
    await post(card(), "Bearer errado");
    expect(logs).toEqual(['{"status":400}', '{"status":401}']);
    const broken = createApp({
      store: { insert: async () => { throw new Error("valor Nome Secreto"); }, all: async () => [] },
      writeTokens: [token],
      readTokens: [],
      log: (line) => logs.push(line),
    });
    const response = await broken(new Request("http://x/events", { method: "POST", headers: { authorization: `Bearer ${token}` }, body: JSON.stringify(card()) }));
    expect(response.status).toBe(500);
    expect(logs.at(-1)).toBe('{"status":500,"error":"Error"}');
  });

  test("sem token configurado tudo é recusado", async () => {
    const closed = createApp({ store: { insert: async () => "inserted", all: async () => [] }, writeTokens: [""], readTokens: [""], log: () => {} });
    const response = await closed(new Request("http://x/entries", { headers: { authorization: "Bearer " } }));
    expect(response.status).toBe(401);
  });
});

describe("eventos", () => {
  test("grava e mostra o que lançaria", async () => {
    expect((await post(card({ counterparty: "PADARIA" }))).status).toBe(201);
    expect(await list()).toMatchObject([{ month: "Abr", description: "PADARIA", amountCents: 5000 }]);
  });

  test("o mesmo id duas vezes grava uma só", async () => {
    const event = card({ id: uid(800) });
    await post(event);
    expect((await post(event)).status).toBe(200);
    expect(await list()).toHaveLength(1);
  });

  test("o mesmo id com outro conteúdo é recusado", async () => {
    await post(card({ id: uid(801) }));
    expect((await post(card({ id: uid(801), amountCents: 1 }))).status).toBe(409);
  });

  test("tira CPF e CNPJ do nome antes de gravar", async () => {
    await post(card({ counterparty: "Fulano 123.456.789-01" }));
    expect((await list())[0].description).toBe("Fulano");
  });

  test.each([
    "Fulano 123  456 789 09",
    "Fulano 123.456.789 - 09",
    "Fulano 123\u00a0456\u00a0789\u00a009",
    "Fulano １２３４５６７８９０９",
    "Fulano 12345678000199",
    "Fulano 123·456·789·09",
    "Fulano 123:456:789:09",
    "Fulano 123.456.789–09",
    "Fulano *** 456 789 **",
    "=+@Fulano",
    "-=Fulano",
  ])("limpa o nome: %s", async (name) => {
    await post(card({ counterparty: name }));
    expect((await list())[0].description).toBe("Fulano");
  });

  test.each([
    ["Loja 12345678909 Exemplo", "Loja Exemplo"],
    ["Ana\nMaria", "Ana Maria"],
  ])("não deixa buraco no nome: %j", async (name, clean) => {
    await post(card({ counterparty: name }));
    expect((await list())[0].description).toBe(clean);
  });

  test("o log não leva nome nem valor", async () => {
    await post(card({ id: uid(802), counterparty: "Nome Secreto", amountCents: 777 }));
    expect(logs.join()).toContain(uid(802));
    expect(logs.join()).not.toContain("Secreto");
    expect(logs.join()).not.toContain("777");
  });

  test.each([
    ["campo extra", { ...card(), text: "aviso cru" }],
    ["valor zero", card({ amountCents: 0 })],
    ["valor quebrado", card({ amountCents: 1.5 })],
    ["banco desconhecido", { ...card(), bank: "X" }],
    ["tipo desconhecido", { ...card(), kind: "outro" }],
    ["data inexistente", card({ at: "2027-02-30T10:00" })],
    ["parcelas demais", card({ installments: 100 })],
    ["Pix parcelado", { ...card(), kind: "pix_sent", installments: 2 }],
    ["id que não é UUID", card({ id: "123.456.789-09" })],
    ["nome longo", card({ counterparty: "a".repeat(81) })],
    ["lista", [card()]],
    ["não é JSON", "{"],
  ])("recusa %s", async (_, body) => {
    expect((await post(body)).status).toBe(400);
  });

  test("recusa corpo grande", async () => {
    expect((await post(" ".repeat(5000))).status).toBe(413);
  });

  test("rota desconhecida", async () => {
    const response = await app(new Request("http://x/", { headers: { authorization: `Bearer ${token}` } }));
    expect(response.status).toBe(404);
  });
});
