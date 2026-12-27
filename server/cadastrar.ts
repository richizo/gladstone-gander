// Cadastra, lista ou remove celulares e reenvia a lista ao Worker.
// Uso: bun run cadastrar <código do app> | --listar | --remover <id>
import { homedir } from "node:os";
import { join } from "node:path";
import { save } from "./files.ts";
import { register } from "./src/register.ts";
import type { Secrets } from "./src/secrets.ts";

async function main() {
  const target = join(homedir(), ".config", "gladstone-gander", "server-secrets.json");
  if (!(await Bun.file(target).exists())) throw new Error("não achei o arquivo de segredos: rode o setup antes");
  const secrets: Secrets = await Bun.file(target).json();

  await register(process.argv.slice(2), secrets, {
    confirm: (question) => prompt(`${question} (s/N)`)?.trim().toLowerCase() === "s",
    publish: async (devices) => {
      const put = Bun.spawn(["bunx", "--no-install", "wrangler", "secret", "put", "DEVICES"], {
        stdin: new Blob([devices]),
        stdout: "inherit",
        stderr: "inherit",
      });
      if ((await put.exited) !== 0) throw new Error("o Worker não foi atualizado: entre com wrangler login e rode de novo");
    },
    save: (value) => save(target, JSON.stringify(value, null, 2)),
    log: (line) => console.log(line),
  });
}

main().catch((error) => {
  // erro que não é nosso pode repetir um trecho do arquivo de segredos
  console.error(error?.constructor === Error ? error.message : `falhou: ${error?.name ?? "erro"}`);
  process.exit(1);
});
