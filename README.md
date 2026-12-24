# hospital-app

Aplicação de teste de agendamento de consultas, desenvolvida por fatias (specs em `docs/specs/`).

- **gateway**: valida o JWT, roteia para o MS Consultas e trata `POST /consultas`, que publica o pedido no Kafka e responde 202.
- **consultas**: MS Consultas (hexagonal), dono do schema `consultas` no Postgres; consome os comandos, grava a consulta, publica o evento e cancela de forma síncrona (`POST /consultas/{id}/cancelar`).
- **lembretes**: MS Lembretes (MVC, sem API além do health): a cada ciclo envia por SMS (Twilio, HTTP direto) o lembrete das consultas AGENDADA que começam nas próximas 24h e grava a tentativa antes de enviar e o resultado depois, no schema `lembretes`: falha certa é tentada a cada ciclo; resultado incerto (timeout de leitura, conexão perdida, queda no meio) só uma vez mais, então nunca passam de 2 SMS por consulta. Usa um usuário próprio do Postgres: só lê o schema `consultas`. Roda em uma única réplica.
- **relatorios**: MS Relatórios (MVC, só ADMIN): `GET /relatorios/consultas-por-status` e `/consultas-por-medico`, com `de` (inclusivo) e `ate` (exclusivo). Lê o schema `consultas` com um usuário próprio do Postgres, só de `SELECT`, e guarda o resultado no Redis por 60 s (`RELATORIO_CACHE_TTL`). Banco indisponível ou lento dá 503.
- **libs/cassandra-log-appender**: appender do Logback (Java puro) que grava os logs INFO+ dos quatro serviços no Cassandra e também a auditoria do MS Consultas, por filas limitadas em memória com thread própria. Nunca bloqueia nem lança: Cassandra parado, pausado ou lento só descarta registros (contados e avisados no console). Sem `CASSANDRA_CONTACT_POINTS`, fica desligado.
- **infra**: Postgres, Keycloak, Kafka (um nó, KRaft), Redis (cache de `GET /consultas/{id}` e `GET /medicos`), WireMock (faz o papel do Twilio), Cassandra (logs e auditoria) e Grafana (painéis).

## Subir

Requer Docker com Compose. Na raiz do repo:

```sh
docker compose -f infra/docker-compose.yml up -d --build --wait
```

Só o gateway (8080), o Keycloak (8081), o Grafana (3000) e o WireMock (8089, para os testes e2e) publicam portas, em 127.0.0.1. O gateway fica em `http://localhost:8080` e o Keycloak em `http://localhost:8081` (usuário `admin` / `admin` no realm `hospital`). Para derrubar e apagar os dados: `docker compose -f infra/docker-compose.yml down -v`.

As senhas do compose e do realm são só para desenvolvimento; podem ser trocadas por variáveis de ambiente (`POSTGRES_PASSWORD`, `KC_ADMIN_USER`, `KC_ADMIN_PASSWORD`, `REDIS_PASSWORD`, `LEMBRETES_DB_PASSWORD`, `RELATORIOS_DB_PASSWORD`, `GRAFANA_PASSWORD`).

### Volume antigo do Postgres

Os usuários `lembretes` e `relatorios` e as permissões deles são criados por `infra/postgres/init`, que o Postgres só executa quando o volume é criado. Quem já tinha um volume de antes da fatia 4 precisa recriá-lo (`docker compose -f infra/docker-compose.yml down -v`, que apaga os dados), ou criar à mão o que está em `infra/postgres/init/01-usuarios.sql` e definir as senhas dos usuários. As tabelas que o MS Consultas criar depois, inclusive em migrations futuras, já nascem legíveis para esses usuários, pelos default privileges do schema.

## Testes e2e

Com a stack no ar (Java 21):

```sh
cd e2e && ./mvnw test
```

## Logs, auditoria e Grafana

Os logs dos quatro serviços (INFO ou acima) e a auditoria do MS Consultas ficam no Cassandra (keyspace `hospital`, schema em `infra/cassandra/schema.cql`, aplicado por um container que roda uma vez e termina). Logs são guardados por 30 dias e a auditoria por 1 ano. O Cassandra roda sem autenticação, só na rede do compose.

O Grafana fica em `http://127.0.0.1:3000`, usuário `admin` e a senha de `GRAFANA_PASSWORD` (padrão `admin`; troque fora do desenvolvimento). Dois painéis já vêm provisionados: **Logs dos serviços** (`/d/logs`, com filtro por serviço, últimas 6 h) e **Auditoria** (`/d/auditoria`, últimas 24 h). Os painéis leem as partições do início e do fim do intervalo: logs até 2 dias seguidos e auditoria até 2 meses seguidos.

Verificação de aceitação (lê o Cassandra, o Grafana e o Docker; precisa de `docker compose`, `curl` e `jq`, com a stack no ar). Ela para e pausa o Cassandra durante a execução e o religa ao sair:

```sh
bash e2e/smoke/006-logs.sh
```

## Testes dos serviços

Os serviços dependem da lib de log: instale-a no `~/.m2` antes de rodar `./mvnw test` neles (`cd libs/cassandra-log-appender && ./mvnw install`; os Dockerfiles já fazem isso). A própria lib também testa contra um Cassandra real, em Testcontainers. Precisam de Docker (Testcontainers sobe Postgres, Kafka e Redis; o teste do lembretes também usa os SQL de `infra/postgres/init` e as migrations do consultas): `./mvnw test` em `libs/cassandra-log-appender`, `services/consultas`, `services/gateway`, `services/lembretes` e `services/relatorios`.

## Specs

- `docs/specs/decisoes.md`: decisões que valem para todas as fatias.
- `docs/specs/NNN-*.md`: uma spec por fatia, com contrato e cenários Gherkin.
