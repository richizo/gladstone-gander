// O app lê o mesmo arquivo: se um lado mudar o formato, um dos dois testes quebra.
import { expect, test } from "bun:test";
import { fingerprint } from "../src/pairing.ts";
import { decryptBody } from "../src/security.ts";
import { tokenHash } from "./client.ts";
import vectors from "./vectors.json";

test("resumo do token e conferência", async () => {
  const { token, fingerprint: expected, ...device } = vectors.device;
  expect(tokenHash(token)).toBe(device.tokenHash);
  expect(await fingerprint(device)).toBe(expected);
});

test("conteúdo cifrado abre com a chave do servidor", async () => {
  const v = vectors.encryption;
  const key = await crypto.subtle.importKey("pkcs8", Buffer.from(v.serverPrivateKey, "base64"), { name: "ECDH", namedCurve: "P-256" }, false, ["deriveBits"]);
  const body = JSON.stringify({ epk: v.ephemeralPublicKey, iv: v.iv, data: v.data });
  expect(await decryptBody(body, key)).toBe(v.plain);
});
