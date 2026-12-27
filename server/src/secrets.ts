export type Secrets = {
  DATABASE_URL: string;
  CLEANUP_DATABASE_URL: string;
  DEVICES: string;
  READERS: string;
  NAME_KEYS: string;
  DECRYPTION_KEYS: string;
};

/** Nenhum erro daqui repete o texto: ele carrega a senha do dono do banco. */
export function ownerUrl(text: string) {
  const found = text.match(/postgres(?:ql)?:\/\/[^\s"']+/);
  if (found) {
    try {
      const url = new URL(found[0]);
      // # ou ? sem codificar cortam o endereço e jogam a senha para o host
      if (url.hostname && url.username && url.password && url.pathname.length > 1) return url;
    } catch {
      // cai no erro fixo abaixo
    }
  }
  throw new Error("não há um endereço postgresql:// válido no arquivo; caracteres especiais na senha precisam de codificação");
}

const base64 = (data: ArrayBuffer | Uint8Array) => btoa(String.fromCharCode(...new Uint8Array(data)));
const random = () => base64(crypto.getRandomValues(new Uint8Array(32)));
// senha e token vão em endereço e cabeçalho: sem +, / nem =
const randomText = () => random().replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");

/**
 * Reaproveita o que já existe: trocar a chave dos nomes perde os nomes, e trocar as senhas
 * derruba o Worker publicado até o próximo envio dos segredos.
 */
export async function buildSecrets(previous: Partial<Secrets>, owner: URL, { rotate = false, hasEvents = false } = {}) {
  if (hasEvents && !previous.NAME_KEYS) {
    throw new Error("o banco já tem eventos e a chave dos nomes não está no arquivo de segredos: restaure a cópia");
  }
  const roleUrl = (role: string, existing: string | undefined) => {
    const url = new URL(owner);
    url.username = role;
    url.password = (!rotate && existing && new URL(existing).password) || randomText();
    return url.toString();
  };

  let publicKey: string | undefined;
  let decryption = previous.DECRYPTION_KEYS;
  if (decryption === undefined) {
    const pair = (await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"])) as CryptoKeyPair;
    decryption = base64(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
    publicKey = base64(await crypto.subtle.exportKey("spki", pair.publicKey));
  }

  const secrets: Secrets = {
    DATABASE_URL: roleUrl("gander_app", previous.DATABASE_URL),
    CLEANUP_DATABASE_URL: roleUrl("gander_cleanup", previous.CLEANUP_DATABASE_URL),
    DEVICES: previous.DEVICES ?? "[]",
    READERS: previous.READERS ?? JSON.stringify([{ id: "leitor", token: randomText() }]),
    NAME_KEYS: previous.NAME_KEYS ?? random(),
    DECRYPTION_KEYS: decryption,
  };
  return { secrets, publicKey };
}
