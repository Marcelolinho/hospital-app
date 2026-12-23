# hospital-app

Aplicação de teste de agendamento de consultas: gateway, MS Consultas, Postgres e Keycloak, desenvolvida por fatias (specs em `docs/specs/`).

## Subir

Requer Docker com Compose. Na raiz do repo:

```sh
docker compose -f infra/docker-compose.yml up -d --build --wait
```

O gateway fica em `http://localhost:8080` e o Keycloak em `http://localhost:8081` (usuário `admin` / `admin` no realm `hospital`). Para derrubar e apagar os dados: `docker compose -f infra/docker-compose.yml down -v`.

As senhas do compose e do realm são só para desenvolvimento; podem ser trocadas por variáveis de ambiente (`POSTGRES_PASSWORD`, `KC_ADMIN_USER`, `KC_ADMIN_PASSWORD`).

## Testes e2e

Com a stack no ar (Java 21):

```sh
cd e2e && ./mvnw test
```

## Specs

- `docs/specs/decisoes.md`: decisões que valem para todas as fatias.
- `docs/specs/NNN-*.md`: uma spec por fatia, com contrato e cenários Gherkin.
