import { PGlite } from "@electric-sql/pglite";
import { beforeEach, describe, expect, test } from "bun:test";
import { createApp } from "../src/app.ts";
import { nameCipher } from "../src/security.ts";
import { createStore, type Query } from "../src/store.ts";
import { deviceKeys, encrypt, serverKeys, signedRequest, type Signing, tokenHash } from "./client.ts";
import { card, uid } from "./fixtures.ts";

const token = "token-de-teste-0123456789abcdef0123";
const reader = "token-de-leitura-0123456789abcdef01";
const phone = deviceKeys();
const server = await serverKeys();
let app: (request: Request) => Promise<Response>;
let logs: string[];

// um banco só para a suíte: criar um PGlite por teste passa perto do limite de tempo
const db = new PGlite();
const query: Query = async (text, params) => (await db.query(text, params)).rows as Record<string, unknown>[];
const schema = await Bun.file(new URL("../src/schema.sql", import.meta.url)).text();
const key = (byte: number) => Buffer.alloc(32, byte).toString("base64");
const cipher = await nameCipher([key(7)]);
const viewer = { id: "leitor", token: reader };
const device = { id: "celular", tokenHash: tokenHash(token), publicKey: phone.publicKey };

beforeEach(async () => {
  await db.query("drop table if exists events");
  await db.exec(schema);
  logs = [];
  app = await createApp({
    store: createStore(query, cipher),
    devices: [device],
    readers: [viewer],
    decryptionKeys: [server.privateKey],
    log: (line) => logs.push(line),
  });
});

const send = (body: string, over: Partial<Signing> = {}) => app(signedRequest(body, { token, privateKey: phone.privateKey, ...over }));
const post = (body: unknown, over: Partial<Signing> = {}) => send(typeof body === "string" ? body : JSON.stringify(body), over);
const get = (path: string, auth = `Bearer ${reader}`) => app(new Request(`https://gander.test${path}`, { headers: { authorization: auth } }));
const list = async () => (await (await get("/entries")).json()) as any[];

describe("acesso", () => {
  test("sem token certo não lê nem grava", async () => {
    expect((await post(card(), { token: "errado" })).status).toBe(401);
    expect((await post(card(), { token: "" })).status).toBe(401);
    expect((await app(new Request("https://gander.test/entries"))).status).toBe(401);
    expect(await list()).toEqual([]);
  });

  test("o resumo do código de cadastro não serve de token", async () => {
    expect((await post(card(), { token: tokenHash(token) })).status).toBe(401);
  });

  test("o token do aparelho não lê e o de leitura não grava", async () => {
    expect((await get("/entries", `Bearer ${token}`)).status).toBe(401);
    expect((await post(card(), { token: reader })).status).toBe(401);
  });

  test("a leitura não pode ficar em cache", async () => {
    expect((await get("/entries")).headers.get("cache-control")).toBe("no-store");
  });

  test("recusa e falha do banco entram no log sem conteúdo", async () => {
    await post(card({ amountCents: 0, counterparty: "Nome Secreto" }));
    await post(card(), { token: "errado" });
    expect(logs).toEqual([
      '{"status":422,"reason":"evento","who":"celular"}',
      '{"status":401,"reason":"token"}',
    ]);
    const broken = await createApp({
      store: { insert: async () => { throw new Error("valor Nome Secreto"); }, near: async () => [], latest: async () => [], month: async () => [] },
      devices: [device],
      readers: [],
      log: (line) => logs.push(line),
    });
    const response = await broken(signedRequest(JSON.stringify(card()), { token, privateKey: phone.privateKey }));
    expect(response.status).toBe(500);
    expect(logs.at(-1)).toBe('{"status":500,"error":"Error"}');
  });

  test("sem token configurado tudo é recusado", async () => {
    const store = createStore(query, cipher);
    const start = (over: object) => createApp({ store, devices: [device], readers: [viewer], log: () => {}, ...over });
    await expect(start({ devices: [{ ...device, tokenHash: "" }] })).rejects.toThrow();
    await expect(start({ readers: [{ id: "leitor", token: "curto" }] })).rejects.toThrow();
    await expect(start({ readers: [{ id: "leitor", token }] })).rejects.toThrow();
    await expect(start({ devices: [{ ...device, publicKey: "AAAA" }] })).rejects.toThrow();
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
    expect((await post(body)).status).toBe(body === "{" ? 400 : 422);
  });

  test("recusa corpo grande", async () => {
    expect((await post(" ".repeat(5000))).status).toBe(413);
  });

  test("rota desconhecida", async () => {
    const response = await app(new Request("https://gander.test/", { headers: { authorization: `Bearer ${token}` } }));
    expect(response.status).toBe(404);
  });
});

describe("HTTPS e assinatura", () => {
  test("sem HTTPS nada é aceito", async () => {
    expect((await post(card(), { url: "http://gander.test/events" })).status).toBe(400);
    expect((await app(new Request("http://gander.test/entries", { headers: { authorization: `Bearer ${reader}` } }))).status).toBe(400);
    expect(await list()).toEqual([]);
  });

  test("assinatura de outra chave é recusada", async () => {
    expect((await post(card(), { privateKey: deviceKeys().privateKey })).status).toBe(401);
  });

  test("corpo alterado depois de assinado é recusado", async () => {
    const original = signedRequest(JSON.stringify(card()), { token, privateKey: phone.privateKey });
    const tampered = new Request(original.url, { method: "POST", headers: original.headers, body: JSON.stringify(card({ amountCents: 1 })) });
    expect((await app(tampered)).status).toBe(401);
  });

  test("assinatura para outro servidor não vale aqui", async () => {
    const other = signedRequest(JSON.stringify(card()), { token, privateKey: phone.privateKey, url: "https://outro.test/events" });
    const moved = new Request("https://gander.test/events", { method: "POST", headers: other.headers, body: await other.text() });
    expect((await app(moved)).status).toBe(401);
  });

  test.each([-6, 6])("relógio %i minutos fora é recusado", async (skew) => {
    expect((await post(card(), { time: Date.now() + skew * 60_000 })).status).toBe(401);
  });

  test("sem assinatura é recusado", async () => {
    const request = new Request("https://gander.test/events", { method: "POST", headers: { authorization: `Bearer ${token}` }, body: JSON.stringify(card()) });
    expect((await app(request)).status).toBe(401);
  });

  // o Android assina em DER, com r e s de tamanho variável
  test("aceita qualquer tamanho de assinatura válida", async () => {
    for (let i = 0; i < 150; i++) expect((await post(card({ id: uid(5000 + i) }))).status).toBe(201);
  });
});

describe("nomes cifrados no banco", () => {
  test("o nome não fica legível e volta na leitura", async () => {
    await post(card({ counterparty: "Maria de Exemplo" }));
    const [row] = await query("select counterparty, device from events");
    expect(String(row!.counterparty)).not.toContain("Maria");
    expect(row!.device).toBe("celular");
    expect((await list())[0].description).toBe("Maria de Exemplo");
  });

  test.each([
    ["nome copiado de outra linha", "counterparty = (select counterparty from events where id = '00000000-0000-4000-8000-000000000810')"],
    ["valor alterado no banco", "amount_cents = 1"],
    ["data alterada no banco", "at = '2027-03-10T10:01'"],
    ["nome corrompido", "counterparty = 'lixo'"],
  ])("%s é sinalizado sem derrubar o resto", async (_, change) => {
    await post(card({ id: uid(810), counterparty: "Um" }));
    await post(card({ id: uid(811), counterparty: "Outro" }));
    await db.query(`update events set ${change} where id = '${uid(811)}'`);
    expect((await post(card({ id: uid(812), amountCents: 123 }))).status).toBe(201);
    expect((await post(card({ id: uid(811), counterparty: "Outro" }))).status).toBe(409);
    const rows = await list();
    expect(rows).toHaveLength(3);
    const bad = rows.find((e) => e.eventIds[0] === uid(811));
    expect(bad).toMatchObject({ description: "(nome ilegível)", launch: false });
    expect(bad.reasons).toContain("registro ilegível ou alterado no banco");
    expect(logs.join()).toContain(`"unreadable":["${uid(811)}"]`);
  });

  test("troca de chave: a antiga ainda abre e a nova passa a cifrar", async () => {
    await post(card({ counterparty: "Antigo" }));
    app = await createApp({ store: createStore(query, await nameCipher([key(9), key(7)])), devices: [device], readers: [viewer], log: () => {} });
    await post(card({ counterparty: "Novo" }));
    expect((await list()).map((e) => e.description).sort()).toEqual(["Antigo", "Novo"]);
    const stored = await query("select counterparty from events");
    expect(new Set(stored.map((row) => String(row.counterparty).split(":")[1])).size).toBe(2);
  });

  test("falha ao montar o log não muda a resposta de um envio gravado", async () => {
    const store = createStore(query, cipher);
    app = await createApp({ store: { ...store, near: async () => { throw new Error("x"); } }, devices: [device], readers: [viewer], log: (line) => logs.push(line) });
    expect((await post(card())).status).toBe(201);
    expect(logs.join()).toContain('"result":"inserted"');
  });

  test("chave de tamanho errado é recusada", async () => {
    await expect(nameCipher([Buffer.alloc(16).toString("base64")])).rejects.toThrow();
    await expect(nameCipher([])).rejects.toThrow();
  });
});

describe("conteúdo cifrado (opcional)", () => {
  test("decifra e grava", async () => {
    const body = await encrypt(JSON.stringify(card({ counterparty: "PADARIA" })), server.publicKey);
    expect(body).not.toContain("PADARIA");
    expect((await send(body, { encryption: "v1" })).status).toBe(201);
    expect((await list())[0].description).toBe("PADARIA");
  });

  test("cifrado para outra chave é recusado", async () => {
    const body = await encrypt(JSON.stringify(card()), (await serverKeys()).publicKey);
    expect((await send(body, { encryption: "v1" })).status).toBe(400);
  });

  test.each(["v2", "v1"])("versão %s com corpo aberto é recusada", async (encryption) => {
    expect((await post(card(), { encryption })).status).toBe(400);
  });
});

describe("trilha e rigor", () => {
  test.each([
    ["assinatura", { privateKey: deviceKeys().privateKey }],
    ["relogio", { time: Date.now() - 600_000 }],
  ])("o log diz o motivo da recusa: %s", async (reason, over) => {
    await post(card(), over);
    expect(logs).toEqual([`{"status":401,"reason":"${reason}","who":"celular"}`]);
  });

  test("toda leitura fica registrada com quem leu", async () => {
    await get("/entries");
    expect(logs).toEqual(['{"read":"entries","who":"leitor"}']);
  });

  test("parâmetro na URL, fora da assinatura, é recusado", async () => {
    expect((await post(card(), { url: "https://gander.test/events?x=1" })).status).toBe(400);
  });

  test("o mesmo UUID em maiúsculas é o mesmo evento", async () => {
    const id = "abcdef00-0000-4000-8000-000000000001";
    await post(card({ id }));
    expect((await post(card({ id: id.toUpperCase() }))).status).toBe(200);
    expect(await list()).toHaveLength(1);
  });

  test("DER fora do formato canônico é recusado", async () => {
    const request = signedRequest(JSON.stringify(card()), { token, privateKey: phone.privateKey });
    const der = Buffer.from(request.headers.get("x-gander-signature")!, "base64");
    const length = der[3]!;
    const padded = Buffer.concat([Buffer.from([0x30, der[1]! + 1, 0x02, length + 1, 0]), der.subarray(4)]);
    // um zero a mais só é canônico quando o número começa sem ele e com o bit alto ligado
    if (length === 32 && der[4]! < 0x80) {
      request.headers.set("x-gander-signature", padded.toString("base64"));
      expect((await app(request)).status).toBe(401);
    }
    request.headers.set("x-gander-signature", Buffer.concat([der, Buffer.from([0])]).toString("base64"));
    expect((await app(request)).status).toBe(401);
  });
});

describe("leitura por mês", () => {
  const month = async (path: string) => (await (await get(path)).json()) as any[];

  test("traz só os lançamentos do mês pedido, inclusive parcelas antigas", async () => {
    await post(card({ counterparty: "PARCELADA", amountCents: 1200, installments: 12, at: "2027-01-10T10:00" }));
    await post(card({ counterparty: "ABRIL", at: "2027-03-10T10:00" }));
    await post(card({ counterparty: "MAIO", at: "2027-04-10T10:00" }));
    expect((await month("/entries/2027-04")).map((e) => e.description).sort()).toEqual(["ABRIL", "PARCELADA"]);
    expect((await month("/entries/2028-01")).map((e) => e.description)).toEqual(["PARCELADA"]);
  });

  test("o Pix no crédito não se separa na virada do mês", async () => {
    await post(card({ kind: "pix_sent", counterparty: "Nome", amountCents: 10000, at: "2027-01-31T23:58" }));
    await post(card({ counterparty: "PIX Sobrenome", amountCents: 10340, at: "2027-02-01T00:01" }));
    expect(await month("/entries/2027-01")).toEqual([]);
  });

  test("o Pix no crédito continua junto numa parcela distante", async () => {
    await post(card({ counterparty: "PIX Sobrenome", amountCents: 10340, installments: 12, at: "2027-01-10T15:00" }));
    await post(card({ kind: "pix_sent", counterparty: "Nome", amountCents: 10000, at: "2027-01-10T15:01" }));
    const rows = await month("/entries/2027-12");
    expect(rows).toHaveLength(1);
    expect(rows[0].eventIds).toHaveLength(2);
  });

  test.each(["/entries/2027-13", "/entries/abc", "/entries/2027-04/x"])("caminho inválido: %s", async (path) => {
    expect((await get(path)).status).toBe(401);
  });

  test("sem mês, lê só os eventos mais recentes", async () => {
    for (let i = 0; i < 205; i++) await query(
      "insert into events (id, device, kind, bank, amount_cents, counterparty, installments, at) values ($1,'c','card_purchase','Pan',1,'x',1,'2027-01-01T00:00')",
      [uid(7000 + i)],
    );
    expect(await list()).toHaveLength(200);
  });
});
