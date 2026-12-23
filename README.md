# hospital-app

Aplicação de teste de agendamento de consultas, desenvolvida por fatias (specs em `docs/specs/`).

- **gateway**: valida o JWT, roteia para o MS Consultas e trata `POST /consultas`, que publica o pedido no Kafka e responde 202.
- **consultas**: MS Consultas (hexagonal), dono do schema `consultas` no Postgres; consome os comandos, grava a consulta, publica o evento e cancela de forma síncrona (`POST /consultas/{id}/cancelar`).
- **infra**: Postgres, Keycloak, Kafka (um nó, KRaft) e Redis (cache de `GET /consultas/{id}` e `GET /medicos`).

## Subir

Requer Docker com Compose. Na raiz do repo:

```sh
docker compose -f infra/docker-compose.yml up -d --build --wait
```

Só o gateway e o Keycloak publicam portas, em 127.0.0.1. O gateway fica em `http://localhost:8080` e o Keycloak em `http://localhost:8081` (usuário `admin` / `admin` no realm `hospital`). Para derrubar e apagar os dados: `docker compose -f infra/docker-compose.yml down -v`.

As senhas do compose e do realm são só para desenvolvimento; podem ser trocadas por variáveis de ambiente (`POSTGRES_PASSWORD`, `KC_ADMIN_USER`, `KC_ADMIN_PASSWORD`, `REDIS_PASSWORD`).

## Testes e2e

Com a stack no ar (Java 21):

```sh
cd e2e && ./mvnw test
```

## Testes dos serviços

Precisam de Docker (Testcontainers sobe Postgres, Kafka e Redis): `cd services/consultas && ./mvnw test` e `cd services/gateway && ./mvnw test`.

## Specs

- `docs/specs/decisoes.md`: decisões que valem para todas as fatias.
- `docs/specs/NNN-*.md`: uma spec por fatia, com contrato e cenários Gherkin.
