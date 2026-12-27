import { parseEvent, type BankEvent } from "./event.ts";
import { entries, months } from "./rules.ts";
import { decryptBody, importPublicKey, sameSecret, sha256, verifySignature } from "./security.ts";
import type { Store } from "./store.ts";

const MAX_BODY = 4096;
// folga para o relógio do aparelho; repetir um envio dentro dela não duplica, porque o id é o mesmo
const MAX_SKEW_MS = 5 * 60_000;
const status = { inserted: 201, same: 200, conflict: 409 } as const;

export type Device = {
  id: string;
  /** Só grava. */
  token: string;
  /** Chave pública P-256 (SPKI em base64); a privada não sai do Android Keystore. */
  publicKey: string;
};

export type Reader = { id: string; token: string };

type Options = {
  store: Store;
  devices: Device[];
  /** Só leem, para um celular comprometido não expor o histórico. */
  readers: Reader[];
  /** Presente quando o servidor aceita conteúdo cifrado além do HTTPS; mais de uma durante uma troca. */
  decryptionKeys?: CryptoKey[];
  log: (line: string) => void;
};

type Outcome = { response: Response; reason?: string; who?: string };
const refuse = (code: number, reason: string, who?: string): Outcome => ({ response: new Response(null, { status: code }), reason, who });

async function find<T extends { token: string }>(items: T[], header: string | null) {
  const given = header?.startsWith("Bearer ") ? header.slice(7) : "";
  let found: T | undefined;
  for (const item of items) if (await sameSecret(given, item.token)) found = item;
  return found;
}

async function readLimited(request: Request) {
  const chunks: Uint8Array[] = [];
  let size = 0;
  for await (const chunk of request.body ?? []) {
    size += chunk.length;
    if (size > MAX_BODY) return null;
    chunks.push(chunk);
  }
  return new Uint8Array(await new Blob(chunks as BlobPart[]).arrayBuffer());
}

// falha na partida em vez de recusar tudo em silêncio depois
function validate(devices: Device[], readers: Reader[]) {
  const all = [...devices, ...readers];
  if (all.some((item) => item.token.length < 32)) throw new Error("token com menos de 32 caracteres");
  if (new Set(all.map((item) => item.token)).size !== all.length) throw new Error("token repetido");
  if (new Set(all.map((item) => item.id)).size !== all.length) throw new Error("id repetido");
}

export async function createApp({ store, devices, readers, decryptionKeys = [], log }: Options) {
  validate(devices, readers);
  const phones = await Promise.all(devices.map(async (device) => ({ ...device, key: await importPublicKey(device.publicKey) })));

  async function checkSignature(request: Request, body: Uint8Array, key: CryptoKey) {
    const timestamp = request.headers.get("x-gander-timestamp") ?? "";
    if (!/^\d{13}$/.test(timestamp) || Math.abs(Date.now() - Number(timestamp)) > MAX_SKEW_MS) return "relogio";
    const { host, pathname } = new URL(request.url);
    const hash = Array.from(await sha256(body as BufferSource), (byte) => byte.toString(16).padStart(2, "0")).join("");
    // o host impede que um envio capturado valha em outro servidor
    const message = ["gander-v1", request.method, host, pathname, timestamp, request.headers.get("x-gander-encryption") ?? "", hash].join("\n");
    return (await verifySignature(key, request.headers.get("x-gander-signature") ?? "", message)) ? null : "assinatura";
  }

  async function open(request: Request, body: Uint8Array) {
    const text = new TextDecoder().decode(body);
    const encryption = request.headers.get("x-gander-encryption");
    if (encryption === null) return JSON.parse(text);
    if (encryption === "v1") {
      for (const key of decryptionKeys) {
        const plain = await decryptBody(text, key).catch(() => null);
        if (plain !== null) return JSON.parse(plain);
      }
    }
    throw new Error("cifra não aceita");
  }

  async function read(request: Request, month: string | undefined): Promise<Outcome> {
    const reader = await find(readers, request.headers.get("authorization"));
    if (!reader) return refuse(401, "token");
    const events = await (month ? store.month(month) : store.latest());
    const unreadable = events.filter((e) => e.unreadable).map((e) => e.id);
    log(JSON.stringify({ read: "entries", who: reader.id, ...(unreadable.length && { unreadable }) }));
    const made = entries(events);
    const wanted = month ? made.filter((e) => `${e.year}-${String(months.indexOf(e.month) + 1).padStart(2, "0")}` === month) : made;
    return { response: Response.json(wanted, { headers: { "cache-control": "no-store" } }) };
  }

  // o log não leva nome nem valor: esses ficam só no banco
  async function record(event: BankEvent, who: string, result: string) {
    try {
      const events = await store.near(event);
      const made = entries(events).filter((e) => e.eventIds.includes(event.id));
      const unreadable = events.filter((e) => e.unreadable).map((e) => e.id);
      const reasons = [...new Set(made.flatMap((e) => e.reasons))];
      log(JSON.stringify({ id: event.id, who, result, entries: made.length, reasons, ...(unreadable.length && { unreadable }) }));
    } catch {
      // o evento já está gravado: responder erro faria o app reenviar para sempre
      log(JSON.stringify({ id: event.id, who, result }));
    }
  }

  async function handle(request: Request): Promise<Outcome> {
    const { protocol, pathname, search } = new URL(request.url);
    // recusa em vez de redirecionar: quem mandou sem HTTPS precisa saber que o token passou aberto
    if (protocol !== "https:") return refuse(400, "https");
    // a assinatura não cobre parâmetros
    if (search) return refuse(400, "rota");
    const path = /^\/entries(?:\/(20\d\d-(?:0[1-9]|1[0-2])))?$/.exec(pathname);
    if (request.method === "GET" && path) return read(request, path[1]);

    const phone = await find(phones, request.headers.get("authorization"));
    if (!phone) return refuse(401, "token");
    if (request.method !== "POST" || pathname !== "/events") return refuse(404, "rota", phone.id);
    const body = await readLimited(request);
    if (body === null) return refuse(413, "tamanho", phone.id);
    const invalid = await checkSignature(request, body, phone.key);
    if (invalid) return refuse(401, invalid, phone.id);

    let input: unknown;
    try {
      input = await open(request, body);
    } catch {
      return refuse(400, "conteudo", phone.id);
    }
    const event = parseEvent(input);
    if (!event) return refuse(400, "evento", phone.id);

    const result = await store.insert(event, phone.id);
    await record(event, phone.id, result);
    return { response: Response.json({ result }, { status: status[result] }) };
  }

  return async (request: Request): Promise<Response> => {
    try {
      const { response, reason, who } = await handle(request);
      if (reason) log(JSON.stringify({ status: response.status, reason, who }));
      return response;
    } catch (error) {
      // só o tipo: a mensagem do banco pode repetir valores da linha
      log(JSON.stringify({ status: 500, error: error instanceof Error ? error.name : typeof error }));
      return new Response(null, { status: 500 });
    }
  };
}
