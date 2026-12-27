import type { Device } from "./app.ts";
import { importPublicKey, sha256 } from "./security.ts";

const fields = ["v", "id", "publicKey", "tokenHash"];
const invalid = () => new Error("código de cadastro inválido: copie de novo do aplicativo");

/** O código não é secreto: leva a chave pública e o resumo do token, nunca o token. */
export async function readCode(text: string): Promise<Device> {
  try {
    const base64 = text.replace(/\s+/g, "").replaceAll("-", "+").replaceAll("_", "/");
    const data = JSON.parse(atob(base64)) as Record<string, unknown>;
    const { v, id, publicKey, tokenHash } = data;
    if (Object.keys(data).some((key) => !fields.includes(key))) throw invalid();
    if (v !== 1 || typeof id !== "string" || !/^[A-Za-z0-9_-]{1,40}$/.test(id)) throw invalid();
    if (typeof tokenHash !== "string" || !/^[0-9a-f]{64}$/.test(tokenHash)) throw invalid();
    if (typeof publicKey !== "string") throw invalid();
    await importPublicKey(publicKey);
    return { id, publicKey, tokenHash };
  } catch {
    throw invalid();
  }
}

/** O aplicativo calcula igual: SHA-256 de "id|publicKey|tokenHash", 16 hexadecimais de quatro em quatro. */
export async function fingerprint({ id, publicKey, tokenHash }: Device) {
  const digest = await sha256(new TextEncoder().encode(`${id}|${publicKey}|${tokenHash}`));
  return Array.from(digest.subarray(0, 8), (byte) => byte.toString(16).padStart(2, "0")).join("").replace(/.{4}(?!$)/g, "$& ");
}

const parse = (devices: string) => JSON.parse(devices) as Device[];

export const addDevice = (devices: string, device: Device) =>
  JSON.stringify([...parse(devices).filter((d) => d.id !== device.id), device]);

export function removeDevice(devices: string, id: string) {
  const rest = parse(devices).filter((d) => d.id !== id);
  if (rest.length === parse(devices).length) throw new Error("não há aparelho com esse id");
  return JSON.stringify(rest);
}
