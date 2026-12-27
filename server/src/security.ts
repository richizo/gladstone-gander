const encoder = new TextEncoder();
const fromBase64 = (text: string) => Uint8Array.from(atob(text), (c) => c.charCodeAt(0));
const toBase64 = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes));
export const sha256 = async (data: BufferSource) => new Uint8Array(await crypto.subtle.digest("SHA-256", data));

// compara os hashes inteiros para o tempo de resposta não entregar o token
export async function sameSecret(given: string, expected: string) {
  // token curto ou vazio é erro de configuração: recusa em vez de abrir
  if (expected.length < 32) return false;
  const [a, b] = await Promise.all([sha256(encoder.encode(given)), sha256(encoder.encode(expected))]);
  return a.reduce((diff, byte, i) => diff | (byte ^ b[i]!), 0) === 0;
}

// o Android assina em DER; o WebCrypto só confere r e s de 32 bytes colados. Só o formato canônico passa.
function derToRaw(der: Uint8Array) {
  const raw = new Uint8Array(64);
  if (der[0] !== 0x30 || der[1] !== der.length - 2) return null;
  let offset = 2;
  for (const end of [32, 64]) {
    const length = der[offset + 1];
    if (der[offset] !== 0x02 || !length || length > 33) return null;
    let value = der.subarray(offset + 2, offset + 2 + length);
    if (value.length !== length) return null;
    if (value[0]! & 0x80) return null;
    if (value.length > 1 && value[0] === 0) {
      if (!(value[1]! & 0x80)) return null;
      value = value.subarray(1);
    }
    if (value.length > 32) return null;
    raw.set(value, end - value.length);
    offset += 2 + length;
  }
  return offset === der.length ? raw : null;
}

export const importPublicKey = (publicKey: string) =>
  crypto.subtle.importKey("spki", fromBase64(publicKey), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);

export async function verifySignature(key: CryptoKey, signature: string, message: string) {
  let raw: Uint8Array | null;
  try {
    raw = derToRaw(fromBase64(signature));
  } catch {
    return false;
  }
  if (!raw) return false;
  return crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, raw as BufferSource, encoder.encode(message));
}

/** Camada além do HTTPS: ECDH com chave descartável do aparelho, HKDF e AES-GCM. */
export async function decryptBody(body: string, privateKey: CryptoKey) {
  const { epk, iv, data } = JSON.parse(body);
  const salt = fromBase64(epk);
  const publicKey = await crypto.subtle.importKey("spki", salt, { name: "ECDH", namedCurve: "P-256" }, false, []);
  const shared = await crypto.subtle.deriveBits({ name: "ECDH", public: publicKey }, privateKey, 256);
  const material = await crypto.subtle.importKey("raw", shared, "HKDF", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "HKDF", hash: "SHA-256", salt, info: encoder.encode("gander-v1") },
    material,
    { name: "AES-GCM", length: 256 },
    false,
    ["decrypt"],
  );
  return new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: fromBase64(iv) }, key, fromBase64(data)));
}

export type NameCipher = {
  seal(name: string, context: string): Promise<string>;
  open(sealed: string, context: string): Promise<string>;
};

/**
 * A primeira chave cifra; as demais só abrem o que foi gravado antes de uma troca.
 * O contexto são os campos do evento: mudar qualquer um deles no banco impede abrir o nome.
 */
export async function nameCipher(secrets: string[]): Promise<NameCipher> {
  const keys = new Map<string, CryptoKey>();
  for (const secret of secrets) {
    const bytes = fromBase64(secret);
    if (bytes.length !== 32) throw new Error("a chave dos nomes precisa de 32 bytes em base64");
    const id = Array.from((await sha256(bytes)).subarray(0, 4), (b) => b.toString(16).padStart(2, "0")).join("");
    keys.set(id, await crypto.subtle.importKey("raw", bytes, "AES-GCM", false, ["encrypt", "decrypt"]));
  }
  const [current] = keys;
  if (!current) throw new Error("falta a chave dos nomes");
  return {
    async seal(name, context) {
      const iv = crypto.getRandomValues(new Uint8Array(12));
      const sealed = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: encoder.encode(context) }, current[1], encoder.encode(name));
      return `v1:${current[0]}:${toBase64(iv)}:${toBase64(new Uint8Array(sealed))}`;
    },
    async open(sealed, context) {
      const [version, id, iv, data] = sealed.split(":");
      const key = keys.get(id ?? "");
      if (version !== "v1" || !key || !iv || !data) throw new Error("nome gravado com formato ou chave desconhecidos");
      const plain = await crypto.subtle.decrypt(
        { name: "AES-GCM", iv: fromBase64(iv), additionalData: encoder.encode(context) },
        key,
        fromBase64(data),
      );
      return new TextDecoder().decode(plain);
    },
  };
}
