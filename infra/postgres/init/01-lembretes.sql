-- Roda uma vez, na criação do volume, como o usuário dono do banco (o mesmo que o Flyway do MS Consultas usa).
-- O MS Lembretes só lê o schema consultas; as tabelas que o Flyway criar depois, inclusive em migrations futuras,
-- já nascem com SELECT para ele (default privileges). O schema lembretes é dele.
create role lembretes login;

create schema if not exists consultas;
grant usage on schema consultas to lembretes;
alter default privileges in schema consultas grant select on tables to lembretes;

create schema lembretes authorization lembretes;
