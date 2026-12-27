import { describe, expect, test } from "bun:test";
import { createApp } from "../src/app.ts";
import { fingerprint, readCode } from "../src/pairing.ts";
import { register } from "../src/register.ts";
import type { Secrets } from "../src/secrets.ts";
import { deviceKeys, tokenHash } from "./client.ts";

const phone = deviceKeys();
const reader = "token-de-leitura-0123456789abcdef01";
const make = (over: object = {}) => ({ v: 1, id: "android-1", publicKey: phone.publicKey, tokenHash: tokenHash("t".repeat(43)), ...over });
const encode = (data: object) => Buffer.from(JSON.stringify(data)).toString("base64url");

function setup(devices: object[] = [], answer = true) {
  const secrets = { DEVICES: JSON.stringify(devices), READERS: JSON.stringify([{ id: "leitor", token: reader }]) } as Secrets;
  const done: string[] = [];
  const lines: string[] = [];
  const io = {
    confirm: (question: string) => (done.push(`pergunta: ${question}`), answer),
    publish: async (value: string) => void done.push(`publica ${value}`),
    save: async (value: Secrets) => void done.push(`grava ${value.DEVICES}`),
    log: (line: string) => void lines.push(line),
  };
  return { secrets, done, lines, io, run: (...args: string[]) => register(args, secrets, io) };
}

describe("cadastrar", () => {
  test("pergunta antes, publica e só depois grava", async () => {
    const { run, done, lines } = setup();
    await run(encode(make()));
    expect(done.map((step) => step.split(" ")[0])).toEqual(["pergunta:", "publica", "grava"]);
    const device = await readCode(encode(make()));
    expect(lines.join("\n")).toContain(await fingerprint(device));
  });

  test("a lista publicada é aceita pelo servidor", async () => {
    const { run, secrets } = setup();
    await run(encode(make()));
    const start = createApp({ store: {} as never, devices: JSON.parse(secrets.DEVICES), readers: JSON.parse(secrets.READERS), log: () => {} });
    await expect(start).resolves.toBeFunction();
  });

  test("sem confirmação, nada muda", async () => {
    const { run, done } = setup([], false);
    await expect(run(encode(make()))).rejects.toThrow("cancelado");
    expect(done).toHaveLength(1);
  });

  test("avisa quando vai substituir um aparelho", async () => {
    const { run, done } = setup([{ id: "android-1", publicKey: phone.publicKey, tokenHash: "0".repeat(64) }]);
    await run(encode(make()));
    expect(done[0]).toContain("Substituir");
  });

  test.each([
    ["id de um leitor", { id: "leitor" }],
    ["token de um leitor", { tokenHash: tokenHash(reader) }],
    ["token de outro aparelho", { id: "android-2", tokenHash: "1".repeat(64) }],
  ])("não publica lista que derrubaria o servidor: %s", async (_, over) => {
    const { run, done } = setup([{ id: "android-1", publicKey: phone.publicKey, tokenHash: "1".repeat(64) }]);
    await expect(run(encode(make(over)))).rejects.toThrow();
    expect(done.some((step) => step.startsWith("publica"))).toBe(false);
  });

  test("a conferência não muda com quebras de linha nem com o tipo de base64", async () => {
    const text = encode(make());
    const variants = [text, `${text.slice(0, 30)}\n ${text.slice(30)}`, Buffer.from(JSON.stringify(make())).toString("base64")];
    const marks = await Promise.all(variants.map(async (code) => fingerprint(await readCode(code))));
    expect(new Set(marks).size).toBe(1);
    expect(marks[0]).toMatch(/^([0-9a-f]{4} ){3}[0-9a-f]{4}$/);
  });

  test("envio falhou: o arquivo não é tocado", async () => {
    const { io, secrets, done } = setup();
    io.publish = async () => {
      throw new Error("sem rede");
    };
    await expect(register([encode(make())], secrets, io)).rejects.toThrow("sem rede");
    expect(done.some((step) => step.startsWith("grava"))).toBe(false);
  });

  test("gravação falhou depois do envio: diz que o Worker ficou à frente", async () => {
    const { io, secrets } = setup();
    io.save = async () => {
      throw new Error("disco cheio");
    };
    await expect(register([encode(make())], secrets, io)).rejects.toThrow("rode o mesmo comando de novo");
  });

  test("listar e remover", async () => {
    const { run, lines, done } = setup([{ id: "android-1", publicKey: phone.publicKey, tokenHash: "1".repeat(64) }]);
    await run("--listar");
    expect(lines.join()).toContain("android-1");
    expect(done).toEqual([]);
    await run("--remover", "android-1");
    expect(done).toEqual(["publica []", "grava []"]);
  });

  test.each([[[]], [["--remover"]], [["--remove", "x"]]])("uso errado: %p", async (args) => {
    const { run, done } = setup();
    await expect(run(...args)).rejects.toThrow("uso");
    expect(done).toEqual([]);
  });
});
