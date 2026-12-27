import { PGlite } from "@electric-sql/pglite";
import { beforeEach, describe, expect, test } from "bun:test";
import { provision } from "../src/provision.ts";
import type { Query } from "../src/store.ts";
import { createWorker, type Env } from "../src/worker.ts";
import { deviceKeys, signedRequest, tokenHash } from "./client.ts";
import { card } from "./fixtures.ts";

const db = new PGlite();
const query: Query = async (text, params) => (await db.query(text, params)).rows as Record<string, unknown>[];
const schema = await Bun.file(new URL("../src/schema.sql", import.meta.url)).text();
const passwords = { app: "senha-de-teste-do-app-0123456789", cleanup: "senha-de-teste-da-limpeza-012345" };
const token = "token-de-teste-0123456789abcdef0123";
const reader = "token-de-leitura-0123456789abcdef01";
const phone = deviceKeys();
let used: string[];
let lines: string[];
let allowed: boolean;
let env: Env;
const idle = { waitUntil: () => {} };

const worker = () =>
  createWorker(
    (url) => {
      used.push(url);
      return query;
    },
    (line) => lines.push(line),
  );
const get = () => new Request("https://gander.test/entries", { headers: { authorization: `Bearer ${reader}`, "cf-connecting-ip": "203.0.113.7" } });

beforeEach(async () => {
  await db.query("reset role");
  await db.query("drop table if exists events");
  await provision(query, schema, passwords);
  used = [];
  lines = [];
  allowed = true;
  env = {
    DATABASE_URL: "url-do-app",
    CLEANUP_DATABASE_URL: "url-da-limpeza",
    DEVICES: JSON.stringify([{ id: "celular", tokenHash: tokenHash(token), publicKey: phone.publicKey }]),
    READERS: JSON.stringify([{ id: "leitor", token: reader }]),
    NAME_KEYS: Buffer.alloc(32, 7).toString("base64"),
    RATE_LIMITER: { limit: async () => ({ success: allowed }) },
  };
});

describe("preparação do banco", () => {
  const as = async (role: string, sql: string) => {
    await db.query(`set role ${role}`);
    try {
      return await query(sql);
    } finally {
      await db.query("reset role");
    }
  };

  test("o usuário do Worker grava e lê, mas não apaga nem altera", async () => {
    await as("gander_app", "select * from events");
    await expect(as("gander_app", "delete from events")).rejects.toThrow();
    await expect(as("gander_app", "update events set bank = 'x'")).rejects.toThrow();
    await expect(as("gander_app", "drop table events")).rejects.toThrow();
  });

  test("o usuário da limpeza não lê nome nem valor e não grava", async () => {
    await as("gander_cleanup", "delete from events where at < '2000'");
    await expect(as("gander_cleanup", "select counterparty from events")).rejects.toThrow();
    await expect(as("gander_cleanup", "select amount_cents from events")).rejects.toThrow();
  });

  test.each([
    ["grant pg_read_all_data to gander_cleanup", "revoke pg_read_all_data from gander_cleanup"],
    ["alter role gander_app createrole", "alter role gander_app nocreaterole"],
    ["grant update on events to public", "revoke update on events from public"],
  ])("privilégio a mais é acusado: %s", async (give, take) => {
    await db.query(give);
    try {
      await expect(provision(query, schema, passwords)).rejects.toThrow("privilégio");
    } finally {
      await db.query(take);
    }
  });

  test("rodar de novo não falha", async () => {
    await provision(query, schema, passwords);
  });

  test("senha com aspas é recusada em vez de virar SQL", async () => {
    await expect(provision(query, schema, { ...passwords, app: "x' superuser --" })).rejects.toThrow();
  });
});

describe("Worker", () => {
  test("grava com o usuário do app e responde a leitura", async () => {
    const app = worker();
    const sent = await app.fetch(signedRequest(JSON.stringify(card()), { token, privateKey: phone.privateKey }), env, idle);
    expect(sent.status).toBe(201);
    expect((await (await app.fetch(get(), env, idle)).json()) as unknown[]).toHaveLength(1);
    expect(used).toEqual(["url-do-app", "url-da-limpeza"]);
  });

  test("acima do limite responde 429 sem tocar no banco", async () => {
    allowed = false;
    expect((await worker().fetch(get(), env, idle)).status).toBe(429);
    expect(used).toEqual([]);
    expect(lines).toEqual(['{"status":429,"reason":"limite"}']);
  });

  test("endereços IPv6 da mesma rede contam juntos", async () => {
    const keys: string[] = [];
    const counted = { ...env, RATE_LIMITER: { limit: async ({ key }: { key: string }) => (keys.push(key), { success: true }) } };
    for (const ip of ["2001:db8:1:2:aaaa::1", "2001:db8:1:2:bbbb::2", "2001:db8::1", "203.0.113.7"]) {
      await worker().fetch(new Request("https://gander.test/", { headers: { "cf-connecting-ip": ip } }), counted, idle);
    }
    expect(keys).toEqual(["2001:db8:1:2", "2001:db8:1:2", "2001:db8:0:0", "203.0.113.7"]);
  });

  test("configuração errada responde 500 sem vazar o valor, e se recupera", async () => {
    const app = worker();
    expect((await app.fetch(get(), { ...env, NAME_KEYS: "segredo-ruim" }, idle)).status).toBe(500);
    expect(lines.join()).not.toContain("segredo");
    expect((await app.fetch(get(), env, idle)).status).toBe(200);
  });

  const old = () =>
    query("insert into events (id, device, kind, bank, amount_cents, counterparty, installments, at) values ('velho','c','card_purchase','Pan',1,'x',1,'2000-01-01T00:00')");
  const exists = async () => (await query("select 1 from events where id = 'velho'")).length === 1;

  // o plano gratuito limita os agendamentos por conta: a limpeza pega carona em um envio aceito
  const run = async (app: ReturnType<typeof worker>, request: Request, over: Partial<Env> = {}) => {
    const pending: Promise<unknown>[] = [];
    const response = await app.fetch(request, { ...env, ...over }, { waitUntil: (p) => void pending.push(p) });
    await Promise.all(pending);
    return { response, pending: pending.length };
  };
  const send = () => signedRequest(JSON.stringify(card()), { token, privateKey: phone.privateKey });

  test("um envio aceito dispara a limpeza com o outro usuário", async () => {
    await old();
    const { response } = await run(worker(), send());
    expect(response.status).toBe(201);
    expect(await exists()).toBe(false);
    expect(used).toEqual(["url-do-app", "url-da-limpeza"]);
    expect(lines).toContain('{"purge":1,"months":13}');
  });

  test("leitura e envio recusado não disparam", async () => {
    await old();
    const app = worker();
    expect((await run(app, get())).pending).toBe(0);
    expect((await run(app, signedRequest(JSON.stringify(card()), { token, privateKey: deviceKeys().privateKey }))).pending).toBe(0);
    expect(await exists()).toBe(true);
  });

  test("roda no máximo uma vez por dia na mesma instância", async () => {
    const app = worker();
    let clock = Date.parse("2027-03-10T00:00:00Z");
    const now = Date.now;
    Date.now = () => clock;
    try {
      expect((await run(app, send())).pending).toBe(1);
      clock += 23 * 3_600_000;
      expect((await run(app, send())).pending).toBe(0);
      clock += 3_600_000;
      expect((await run(app, send())).pending).toBe(1);
    } finally {
      Date.now = now;
    }
  });

  test("depois de falhar, tenta de novo em uma hora", async () => {
    const app = worker();
    let clock = Date.parse("2027-03-10T00:00:00Z");
    const now = Date.now;
    Date.now = () => clock;
    try {
      const broken = { RETENTION_MONTHS: "zero" };
      expect((await run(app, send(), broken)).pending).toBe(1);
      clock += 59 * 60_000;
      expect((await run(app, send(), broken)).pending).toBe(0);
      clock += 60_000;
      expect((await run(app, send())).pending).toBe(1);
      clock += 3_600_000;
      expect((await run(app, send())).pending).toBe(0);
    } finally {
      Date.now = now;
    }
  });

  test("falha na limpeza vai para o log sem mudar a resposta do envio", async () => {
    const { response } = await run(worker(), send(), { RETENTION_MONTHS: "zero" });
    expect(response.status).toBe(201);
    expect(lines).toContain('{"purge":"falhou","error":"Error"}');
  });
});
