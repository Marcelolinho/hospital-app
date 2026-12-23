#!/bin/sh
# As senhas vêm do ambiente do container; ficam fora do .sql.
set -e
psql -v ON_ERROR_STOP=1 -v lembretes="$LEMBRETES_DB_PASSWORD" -v relatorios="$RELATORIOS_DB_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
alter role lembretes password :'lembretes';
alter role relatorios password :'relatorios';
SQL
