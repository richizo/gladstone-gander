// Faz no teste o que o app fará: assina com a chave do aparelho e, se pedido, cifra o corpo.
import { createSign, generateKeyPairSync } from "node:crypto";

const base64 = (data: ArrayBuffer | Uint8Array) => Buffer.from(data as ArrayBuffer).toString("base64");

export function deviceKeys() {
  const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
  return { publicKey: base64(publicKey.export({ type: "spki", format: "der" })), privateKey };
}

export const tokenHash = (token: string) => new Bun.CryptoHasher("sha256").update(token).digest("hex");

export async function serverKeys() {
  const pair = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
  return pair as CryptoKeyPair;
}

export async function encrypt(plain: string, serverPublic: CryptoKey) {
  const own = await serverKeys();
  const epk = new Uint8Array(await crypto.subtle.exportKey("spki", own.publicKey));
  const shared = await crypto.subtle.deriveBits({ name: "ECDH", public: serverPublic }, own.privateKey, 256);
  const material = await crypto.subtle.importKey("raw", shared, "HKDF", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "HKDF", hash: "SHA-256", salt: epk, info: new TextEncoder().encode("gander-v1") },
    material,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt"],
  );
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const data = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, new TextEncoder().encode(plain));
  return JSON.stringify({ epk: base64(epk), iv: base64(iv), data: base64(data) });
}

export type Signing = {
  token: string;
  privateKey: ReturnType<typeof deviceKeys>["privateKey"];
  time?: number;
  url?: string;
  encryption?: string;
};

export function signedRequest(body: string, { token, privateKey, time = Date.now(), url = "https://gander.test/events", encryption = "" }: Signing) {
  const { host, pathname } = new URL(url);
  const hash = new Bun.CryptoHasher("sha256").update(body).digest("hex");
  const message = ["gander-v1", "POST", host, pathname, String(time), encryption, hash].join("\n");
  const headers: Record<string, string> = {
    authorization: `Bearer ${token}`,
    "x-gander-timestamp": String(time),
    "x-gander-signature": createSign("SHA256").update(message).sign(privateKey, "base64"),
  };
  if (encryption) headers["x-gander-encryption"] = encryption;
  return new Request(url, { method: "POST", headers, body });
}
