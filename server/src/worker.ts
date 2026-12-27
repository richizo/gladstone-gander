import { neon } from "@neondatabase/serverless";
import { createApp } from "./app.ts";
import { purge, retentionMonths } from "./retention.ts";
import { nameCipher } from "./security.ts";
import { createStore, type Query } from "./store.ts";

export type Env = {
  DATABASE_URL: string;
  CLEANUP_DATABASE_URL: string;
  /** JSON: [{ id, tokenHash, publicKey }] */
  DEVICES: string;
  /** JSON: [{ id, token }] */
  READERS: string;
  /** Base64 separados por vírgula; a primeira cifra. */
  NAME_KEYS: string;
  /** PKCS8 em base64 separados por vírgula; vazio desliga a cifra do corpo. */
  DECRYPTION_KEYS?: string;
  RETENTION_MONTHS?: string;
  RATE_LIMITER: { limit(options: { key: string }): Promise<{ success: boolean }> };
};

// uma conexão IPv6 costuma ter um /64 inteiro para si: contar por endereço não limitaria nada
function limitKey(ip: string) {
  if (!ip.includes(":")) return ip;
  const [head = "", tail] = ip.split("::");
  const before = head.split(":").filter(Boolean);
  const after = tail?.split(":").filter(Boolean) ?? [];
  const groups = tail === undefined ? before : [...before, ...Array(8 - before.length - after.length).fill("0"), ...after];
  return groups.slice(0, 4).join(":");
}

const DAY_MS = 86_400_000;
const RETRY_MS = 3_600_000;

type Context = { waitUntil(task: Promise<unknown>): void };

const list = (value: string | undefined) => (value ?? "").split(",").filter(Boolean);

const privateKey = (pkcs8: string) =>
  crypto.subtle.importKey(
    "pkcs8",
    Uint8Array.from(atob(pkcs8), (c) => c.charCodeAt(0)),
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );

export function createWorker(connect: (url: string) => Query, log: (line: string) => void) {
  let app: ReturnType<typeof createApp> | undefined;
  let nextPurge = 0;

  // sem cron: o plano gratuito limita os agendamentos por conta. Cada instância tenta uma vez por dia,
  // e repetir entre instâncias é inofensivo. Sem envios aceitos, o que venceu continua no banco.
  const clean = async (env: Env) => {
    try {
      const months = retentionMonths(env.RETENTION_MONTHS);
      log(JSON.stringify({ purge: await purge(connect(env.CLEANUP_DATABASE_URL), months), months }));
    } catch (error) {
      nextPurge = Date.now() + RETRY_MS;
      log(JSON.stringify({ purge: "falhou", error: error instanceof Error ? error.name : typeof error }));
    }
  };

  const build = async (env: Env) =>
    createApp({
      store: createStore(connect(env.DATABASE_URL), await nameCipher(list(env.NAME_KEYS))),
      devices: JSON.parse(env.DEVICES),
      readers: JSON.parse(env.READERS),
      decryptionKeys: await Promise.all(list(env.DECRYPTION_KEYS).map(privateKey)),
      log,
    });

  return {
    async fetch(request: Request, env: Env, context: Context): Promise<Response> {
      try {
        // antes de qualquer trabalho: token errado também gasta cota
        const { success } = await env.RATE_LIMITER.limit({ key: limitKey(request.headers.get("cf-connecting-ip") ?? "") });
        if (!success) {
          log(JSON.stringify({ status: 429, reason: "limite" }));
          return new Response(null, { status: 429 });
        }
        app ??= build(env);
        const response = await (await app)(request);
        // só depois de um envio autenticado e aceito: ninguém de fora dispara um DELETE
        if (request.method === "POST" && response.ok && Date.now() >= nextPurge) {
          nextPurge = Date.now() + DAY_MS;
          context.waitUntil(clean(env));
        }
        return response;
      } catch (error) {
        app = undefined;
        // só o tipo: a mensagem pode repetir um segredo mal formado
        log(JSON.stringify({ status: 500, reason: "configuracao", error: error instanceof Error ? error.name : typeof error }));
        return new Response(null, { status: 500 });
      }
    },
  };
}

export default createWorker((url) => {
  const sql = neon(url);
  return async (text, params) => (await sql.query(text, params)) as Record<string, unknown>[];
}, console.log);
