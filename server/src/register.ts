import { checkAccess, type Device, type Reader } from "./app.ts";
import { addDevice, fingerprint, readCode, removeDevice } from "./pairing.ts";
import type { Secrets } from "./secrets.ts";

export type Io = {
  confirm(question: string): boolean;
  publish(devices: string): Promise<void>;
  save(secrets: Secrets): Promise<void>;
  log(line: string): void;
};

const usage = () => new Error("uso: bun run cadastrar <código do app> | --listar | --remover <id>");

export async function register(args: string[], secrets: Secrets, io: Io) {
  const [first, ...rest] = args;
  if (!first) throw usage();
  const current = JSON.parse(secrets.DEVICES) as Device[];

  if (first === "--listar") {
    io.log(current.map((device) => device.id).join("\n") || "nenhum aparelho");
    return;
  }

  if (first === "--remover") {
    if (rest.length !== 1) throw usage();
    secrets.DEVICES = removeDevice(secrets.DEVICES, rest[0]!);
  } else {
    if (first.startsWith("-")) throw usage();
    // o terminal pode ter quebrado o código em pedaços
    const device = await readCode(args.join(""));
    const devices = addDevice(secrets.DEVICES, device);
    // uma lista que o servidor recusa ao iniciar derruba também a leitura
    await checkAccess(JSON.parse(devices) as Device[], JSON.parse(secrets.READERS) as Reader[]);
    io.log(`Aparelho: ${device.id}\nConferência: ${await fingerprint(device)}`);
    const replacing = current.some((item) => item.id === device.id) ? "Substituir o aparelho já cadastrado. " : "";
    if (!io.confirm(`${replacing}A conferência é igual à do aplicativo?`)) throw new Error("cancelado: nada mudou");
    secrets.DEVICES = devices;
  }

  // o Worker primeiro: se o envio falhar, o arquivo continua igual ao que está publicado
  await io.publish(secrets.DEVICES);
  try {
    await io.save(secrets);
  } catch {
    throw new Error("o Worker foi atualizado, mas o arquivo de segredos não: rode o mesmo comando de novo");
  }
  io.log("Feito. Atualize a cópia do arquivo de segredos no cofre.");
}
