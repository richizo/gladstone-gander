import type { Query } from "./store.ts";

type Passwords = { app: string; cleanup: string };

const grants = {
  gander_app: "select, insert on events",
  gander_cleanup: "select (id, kind, bank, at, installments), delete on events",
};

// o driver HTTP aceita um comando por vez
const statements = (schema: string) =>
  schema
    .replace(/^\s*--.*$/gm, "")
    .split(";")
    .map((statement) => statement.trim())
    .filter(Boolean);

/** Roda uma vez, com o dono do banco: cria a tabela e os dois usuários de privilégio mínimo. */
export async function provision(owner: Query, schema: string, passwords: Passwords) {
  // vão dentro do SQL porque create role não aceita parâmetro
  for (const password of Object.values(passwords)) {
    if (!/^[\w-]{30,}$/.test(password)) throw new Error("senha de banco fora do formato esperado");
  }
  for (const statement of statements(schema)) await owner(statement);
  for (const [role, grant] of Object.entries(grants)) {
    const password = role === "gander_app" ? passwords.app : passwords.cleanup;
    const [existing] = await owner("select 1 from pg_roles where rolname = $1", [role]);
    await owner(`${existing ? "alter" : "create"} role ${role} login password '${password}'`);
    await owner(`revoke all on events from ${role}`);
    await owner(`grant ${grant} to ${role}`);
  }
  const [excess] = await owner(`
    select
      has_table_privilege('gander_app', 'events', 'UPDATE, DELETE, TRUNCATE')
      or has_column_privilege('gander_cleanup', 'events', 'counterparty', 'SELECT')
      or has_column_privilege('gander_cleanup', 'events', 'amount_cents', 'SELECT')
      or has_table_privilege('gander_cleanup', 'events', 'INSERT, UPDATE, TRUNCATE')
      or exists (select 1 from pg_roles where rolname in ('gander_app', 'gander_cleanup')
                 and (rolsuper or rolcreaterole or rolcreatedb or rolbypassrls))
      or exists (select 1 from pg_auth_members m join pg_roles r on r.oid = m.member
                 where r.rolname in ('gander_app', 'gander_cleanup')) as found`);
  if (excess?.found !== false) throw new Error("um dos usuários do Worker tem privilégio a mais: revise os papéis no banco");
}
