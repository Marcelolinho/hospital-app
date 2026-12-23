#!/bin/sh
# A senha vem do ambiente do container; fica fora do .sql.
set -e
psql -v ON_ERROR_STOP=1 -v senha="$LEMBRETES_DB_PASSWORD" --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
alter role lembretes password :'senha';
SQL
