-- Aplicado uma vez, fora do Worker: o usuário do banco em produção só precisa de SELECT e INSERT.
-- Criar os dois usuários por SQL (create role ... login). Os criados pelo console da Neon entram em
-- neon_superuser, que lê e apaga apesar do revoke. Conferir depois de criar (tem de dar false):
--   select has_table_privilege('gander_app', 'events', 'DELETE');
-- O usuário do Worker não cria nem apaga:
--   revoke all on events from gander_app;
--   grant select, insert on events to gander_app;
-- A limpeza por prazo usa outro usuário, sem ler valor nem nome:
--   revoke all on events from gander_cleanup;
--   grant select (id, kind, bank, at, installments), delete on events to gander_cleanup;
create table if not exists events (
  id text primary key,
  device text not null,
  kind text not null,
  bank text not null,
  amount_cents integer not null,
  counterparty text not null,
  installments integer not null check (installments between 1 and 99),
  at text not null,
  received_at timestamptz not null default now()
);

create index if not exists events_at on events (at);
