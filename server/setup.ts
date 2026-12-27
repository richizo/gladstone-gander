// Prepara o banco e gera os segredos. Não imprime nenhum valor.
// Uso: bun run setup <arquivo com o endereço de dono do banco> [--trocar-senhas]
import { neon } from "@neondatabase/serverless";
import { chmod, mkdir, rename, rm, stat, writeFile } from "node:fs/promises";
import { homedir } from "node:os";
import { join } from "node:path";
import { provision } from "./src/provision.ts";
import { buildSecrets, ownerUrl, type Secrets } from "./src/secrets.ts";
import type { Query } from "./src/store.ts";

async function main() {
  const [source, ...flags] = process.argv.slice(2);
  if (!source) throw new Error("informe o arquivo com o endereço do banco");
  if (flags.some((flag) => flag !== "--trocar-senhas")) throw new Error("opção desconhecida: só existe --trocar-senhas");
  if ((await stat(source)).mode & 0o077) throw new Error("o arquivo com o endereço precisa ser só seu: chmod 600");
  const owner = ownerUrl(await Bun.file(source).text());

  const folder = join(homedir(), ".config", "gladstone-gander");
  const target = join(folder, "server-secrets.json");
  await mkdir(folder, { recursive: true, mode: 0o700 });
  await chmod(folder, 0o700);

  // arquivo novo e troca de nome: cair no meio não trunca a única cópia das chaves
  const save = async (path: string, content: string) => {
    await rm(`${path}.novo`, { force: true });
    await writeFile(`${path}.novo`, content, { flag: "wx", mode: 0o600 });
    await rename(`${path}.novo`, path);
  };

  const sql = neon(owner.toString());
  const query: Query = async (text, params) => (await sql.query(text, params)) as Record<string, unknown>[];
  const [table] = await query("select to_regclass('public.events') is not null as there");
  const hasEvents = table?.there === true && (await query("select 1 from events limit 1")).length > 0;

  const previous: Partial<Secrets> = (await Bun.file(target).exists()) ? await Bun.file(target).json() : {};
  const { secrets, publicKey } = await buildSecrets(previous, owner, { rotate: flags.includes("--trocar-senhas"), hasEvents });

  // grava antes de mexer no banco: se cair no meio, rodar de novo conserta
  await save(target, JSON.stringify(secrets, null, 2));
  // a pública vai para o app, para a cifra opcional
  if (publicKey) await save(join(folder, "server-public-key.txt"), `${publicKey}\n`);

  const schema = await Bun.file(new URL("./src/schema.sql", import.meta.url)).text();
  const passwordOf = (url: string) => new URL(url).password;
  await provision(query, schema, { app: passwordOf(secrets.DATABASE_URL), cleanup: passwordOf(secrets.CLEANUP_DATABASE_URL) });

  console.log(`Banco pronto. Segredos em ${target} (só você lê). Guarde uma cópia cifrada fora desta máquina.`);
  if (flags.includes("--trocar-senhas")) console.log("Senhas trocadas: reenvie os segredos já, o Worker está sem acesso.");
}

main().catch((error) => {
  // só nome e código: a mensagem do banco pode repetir o SQL, que leva senha
  const own = error?.constructor === Error;
  console.error(own ? error.message : `falhou: ${error?.name ?? "erro"} ${error?.code ?? ""}`);
  process.exit(1);
});
