import { describe, expect, test } from "bun:test";
import { addDevice, readCode, removeDevice } from "../src/pairing.ts";
import { deviceKeys } from "./client.ts";

const phone = deviceKeys();
const hash = "ab".repeat(32);
const code = (over: object = {}) =>
  Buffer.from(JSON.stringify({ v: 1, id: "android-1a2b3c4d", publicKey: phone.publicKey, tokenHash: hash, ...over })).toString("base64url");

describe("código de cadastro", () => {
  test("vira um aparelho, mesmo com quebras de linha da cópia", async () => {
    const text = code();
    const device = await readCode(`  ${text.slice(0, 40)}\n${text.slice(40)}  `);
    expect(device).toEqual({ id: "android-1a2b3c4d", publicKey: phone.publicKey, tokenHash: hash });
  });

  test.each([
    ["versão desconhecida", { v: 2 }],
    ["campo a mais", { token: "x" }],
    ["id estranho", { id: "a b" }],
    ["hash curto", { tokenHash: "abcd" }],
    ["chave inválida", { publicKey: "AAAA" }],
  ])("recusa: %s", async (_, over) => {
    await expect(readCode(code(over))).rejects.toThrow("código");
  });

  test("recusa texto que não é código", async () => {
    await expect(readCode("qualquer coisa")).rejects.toThrow("código");
  });

  test("cadastrar de novo o mesmo aparelho substitui; remover tira", async () => {
    const first = await readCode(code());
    const again = { ...first, tokenHash: "cd".repeat(32) };
    const list = addDevice(addDevice("[]", first), again);
    expect(JSON.parse(list)).toEqual([again]);
    expect(removeDevice(list, first.id)).toBe("[]");
    expect(() => removeDevice(list, "outro")).toThrow("aparelho");
  });
});
