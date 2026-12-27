import { parseEvent } from "./event.ts";
import { entries } from "./rules.ts";
import type { Store } from "./store.ts";

const MAX_BODY = 4096;
const status = { inserted: 201, same: 200, conflict: 409 } as const;

type Options = {
  store: Store;
  /** Um por aparelho: só grava. */
  writeTokens: string[];
  /** Só lê, para um celular comprometido não expor o histórico. */
  readTokens: string[];
  log: (line: string) => void;
};

const digest = async (text: string) => new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));

// compara os hashes inteiros para o tempo de resposta não entregar o token
async function authorized(header: string | null, tokens: string[]) {
  const given = await digest(header?.startsWith("Bearer ") ? header.slice(7) : "");
  let found = false;
  for (const token of tokens) {
    // token curto ou vazio é erro de configuração: recusa tudo em vez de abrir
    if (token.length < 32) continue;
    const expected = await digest(token);
    found = expected.reduce((diff, byte, i) => diff | (byte ^ given[i]!), 0) === 0 || found;
  }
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
  return new Blob(chunks as BlobPart[]).text();
}

export function createApp({ store, writeTokens, readTokens, log }: Options) {
  async function handle(request: Request): Promise<Response> {
    const { pathname } = new URL(request.url);
    const reading = request.method === "GET" && pathname === "/entries";
    const allowed = await authorized(request.headers.get("authorization"), reading ? readTokens : writeTokens);
    if (!allowed) return new Response(null, { status: 401 });

    if (reading) return Response.json(entries(await store.all()), { headers: { "cache-control": "no-store" } });
    if (request.method !== "POST" || pathname !== "/events") return new Response(null, { status: 404 });

    const body = await readLimited(request);
    if (body === null) return new Response(null, { status: 413 });
    let input: unknown;
    try {
      input = JSON.parse(body);
    } catch {
      return new Response(null, { status: 400 });
    }
    const event = parseEvent(input);
    if (!event) return new Response(null, { status: 400 });

    const result = await store.insert(event);
    // o log não leva nome nem valor: esses ficam só no banco
    const made = entries(await store.all()).filter((e) => e.eventIds.includes(event.id));
    log(JSON.stringify({ id: event.id, result, entries: made.length, reasons: [...new Set(made.flatMap((e) => e.reasons))] }));
    return Response.json({ result }, { status: status[result] });
  }

  return async (request: Request): Promise<Response> => {
    try {
      const response = await handle(request);
      if (response.status >= 400 && response.status !== 409) log(JSON.stringify({ status: response.status }));
      return response;
    } catch (error) {
      // só o tipo: a mensagem do banco pode repetir valores da linha
      log(JSON.stringify({ status: 500, error: error instanceof Error ? error.name : typeof error }));
      return new Response(null, { status: 500 });
    }
  };
}
