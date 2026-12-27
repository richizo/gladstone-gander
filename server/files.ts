import { rename, rm, writeFile } from "node:fs/promises";

// arquivo novo e troca de nome: cair no meio não trunca a única cópia das chaves
export async function save(path: string, content: string) {
  await rm(`${path}.novo`, { force: true });
  await writeFile(`${path}.novo`, content, { flag: "wx", mode: 0o600 });
  await rename(`${path}.novo`, path);
}
