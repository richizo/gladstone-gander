import { describe, expect, test } from "bun:test";
import { buildSecrets, ownerUrl } from "../src/secrets.ts";

const owner = ownerUrl("postgresql://dono:senha-do-dono@host.test/banco?sslmode=require");

describe("endereço do dono", () => {
  test.each(["postgresql://dono:se#nha-secreta@host/b", "postgresql://dono:senha-secreta@host:abc/b", "nada aqui senha-secreta"])(
    "erro não repete o endereço",
    (text) => {
      let message = "";
      try {
        ownerUrl(text);
      } catch (error) {
        message = Bun.inspect(error);
      }
      expect(message).not.toBe("");
      expect(message).not.toContain("secreta");
    },
  );
});

describe("segredos", () => {
  test("usa os usuários de privilégio mínimo, não o dono", async () => {
    const { secrets, publicKey } = await buildSecrets({}, owner);
    expect(new URL(secrets.DATABASE_URL).username).toBe("gander_app");
    expect(new URL(secrets.CLEANUP_DATABASE_URL).username).toBe("gander_cleanup");
    expect(JSON.stringify(secrets)).not.toContain("senha-do-dono");
    expect(publicKey).toBeString();
  });

  test("rodar de novo não muda nada, para o Worker não cair", async () => {
    const first = await buildSecrets({}, owner);
    const second = await buildSecrets(first.secrets, owner);
    expect(second.secrets).toEqual(first.secrets);
    expect(second.publicKey).toBeUndefined();
  });

  test("troca as senhas só quando pedido, mantendo as chaves", async () => {
    const first = (await buildSecrets({}, owner)).secrets;
    const second = (await buildSecrets(first, owner, { rotate: true })).secrets;
    expect(second.DATABASE_URL).not.toBe(first.DATABASE_URL);
    expect(second.NAME_KEYS).toBe(first.NAME_KEYS);
  });

  test("cifra desligada continua desligada", async () => {
    const first = (await buildSecrets({}, owner)).secrets;
    const second = await buildSecrets({ ...first, DECRYPTION_KEYS: "" }, owner);
    expect(second.secrets.DECRYPTION_KEYS).toBe("");
    expect(second.publicKey).toBeUndefined();
  });

  test("sem a chave antiga e com eventos no banco, para", async () => {
    await expect(buildSecrets({}, owner, { hasEvents: true })).rejects.toThrow("chave dos nomes");
  });
});
