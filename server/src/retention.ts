import type { Query } from "./store.ts";

const DEFAULT_MONTHS = 13;

function check(months: number) {
  if (!Number.isInteger(months) || months < 1 || months > 120) throw new Error("retenção precisa ser de 1 a 120 meses");
  return months;
}

/** Lê RETENTION_MONTHS. Valor errado falha: adivinhar um prazo aqui apagaria dados. */
export function retentionMonths(setting: string | undefined) {
  if (setting === undefined) return DEFAULT_MONTHS;
  return check(/^\d+$/.test(setting) ? Number(setting) : Number.NaN);
}

/**
 * Roda com um usuário do banco próprio, o único com DELETE.
 * As parcelas são recalculadas do evento, por isso o prazo conta a partir da última.
 * Cobrança e Pix a até 10 minutos valem pelo que vence mais tarde: apagar só um lado do
 * Pix no crédito deixaria um gasto falso.
 */
export async function purge(query: Query, months: number, now = new Date()) {
  const deleted = await query(
    `delete from events as e
     where (
       select max(n.at::timestamp + make_interval(months => n.installments - 1))
       from events as n
       where n.id = e.id or (
         n.bank = e.bank and n.kind <> e.kind
         and n.at between to_char(e.at::timestamp - interval '10 minutes', 'YYYY-MM-DD"T"HH24:MI')
                      and to_char(e.at::timestamp + interval '10 minutes', 'YYYY-MM-DD"T"HH24:MI')
       )
     ) + make_interval(months => $1::int) < $2::timestamp
     returning id`,
    [check(months), now.toISOString().slice(0, 19)],
  );
  return deleted.length;
}
