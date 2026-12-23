-- Roda uma vez, na criação do volume, como o usuário dono do banco (o mesmo que o Flyway do MS Consultas usa).
-- Os serviços que leem o schema consultas só têm SELECT nele; as tabelas que o Flyway criar depois, inclusive em
-- migrations futuras, já nascem com SELECT para eles (default privileges). Nenhum recebe INSERT, UPDATE, DELETE nem CREATE.
create role lembretes login;
create role relatorios login;

create schema if not exists consultas;
grant usage on schema consultas to lembretes, relatorios;
alter default privileges in schema consultas grant select on tables to lembretes, relatorios;

-- O MS Lembretes é dono do schema lembretes. O MS Relatórios não persiste nada e não tem schema.
create schema lembretes authorization lembretes;
