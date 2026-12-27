-- Aplicado uma vez, fora do Worker: o usuário do banco em produção só precisa de SELECT e INSERT.
-- O usuário do Worker não cria nem apaga:
--   revoke all on events from gander_app;
--   grant select, insert on events to gander_app;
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
