# Decisões

Vale para todas as specs. Se uma spec contradisser este arquivo, é erro: corrija um dos dois.

## Fluxo de trabalho
1. O usuário envia os cenários da fatia.
2. Os cenários viram Gherkin na spec e testes e2e 1:1, que devem falhar pelo motivo certo.
3. O usuário aprova os testes. Depois disso, só mudam com o aval dele.
4. Implementação até a suíte inteira ficar verde, incluindo as fatias anteriores.
5. PR da branch `feat/NNN-<fatia>` para `main`.

Fatias: 0 esqueleto, 1 cadastros, 2 agendar, 3 cancelar, 4 lembretes, 5 relatórios, 6 Cassandra + Grafana, 7 front Angular, 8 Kubernetes. As fatias 6 a 8 ainda não têm spec.

## Plataforma
- Java 21 + Spring Boot, projetos Maven independentes, cada um com `mvnw` e Dockerfile.
- Pastas: `services/{gateway,consultas,relatorios,lembretes}`, `libs/`, `e2e/`, `infra/`.
- Build Docker com contexto na raiz do repo, para instalar `libs/` antes do serviço.
- Configuração por variável de ambiente e health check em todo serviço, já pensando no Kubernetes.
- MS Consultas hexagonal. MS Relatórios e MS Lembretes MVC. Front Angular em MVVM.
- Cada container entra no compose na fatia que o usa.

## Dados
- Uma instância Postgres. O schema `consultas` pertence ao MS Consultas, único que escreve nele.
- MS Relatórios e MS Lembretes usam usuários de banco próprios, só com `SELECT` em `consultas`.
- MS Lembretes escreve no schema `lembretes`. MS Relatórios não persiste nada, então não tem schema.
- Migrations com Flyway, em cada serviço que tem schema.
- Exclusão é sempre lógica (`ativo=false`). Unicidade vale só entre ativos.

## Segurança
- Keycloak, realm `hospital`, papéis `ADMIN`, `MEDICO` e `PACIENTE` em `realm_access.roles`.
- O gateway valida o JWT e repassa o Bearer. Cada MS com API valida o token e os papéis de novo.
- O vínculo entre usuário e cadastro é o `sub` do token.

| Ação | ADMIN | MEDICO | PACIENTE |
|---|---|---|---|
| Criar, editar e excluir especialidade e médico | sim | não | não |
| Ler especialidades e médicos | sim | sim | sim |
| Ler, editar e excluir pacientes | todos | não | o próprio |
| Criar paciente | não | não | o próprio |
| Agendar e cancelar consulta | não | não | as próprias |
| Ler consultas | todas | a própria agenda | as próprias |
| Relatórios | sim | não | não |

## Convenções da API
- Erros em ProblemDetail (RFC 9457). 401 sem token válido; 403 sem o papel exigido.
- 400 para JSON malformado, campo ausente, formato inválido ou campo desconhecido.
- Datas em ISO-8601 com offset, `timestamptz` no banco. Em query string, o `+` do offset vai como `%2B`.
- Períodos: `de` inclusivo, `ate` exclusivo.
- Paginação: `page` a partir de 0, `size` padrão 20 e máximo 100. Resposta: `content`, `page`, `size`, `totalElements`, `totalPages`.

## Testes e2e
- JUnit5 + RestAssured + Awaitility, contra o compose já no ar.
- Asserts só pela API pública e pelo WireMock, que faz o papel do Twilio.
- Sem reset: cada teste cria seus usuários pela Admin API do Keycloak e usa dados e períodos únicos. Só o ADMIN é seed.
- O que o e2e não enxerga (concorrência, mensagem repetida, evict de cache) é testado no próprio serviço.

## Desvios do diagrama
- MS Relatórios usa Redis; no diagrama, só o MS Consultas.
- Os quatro serviços gravam logs no Cassandra; no diagrama, só o MS Consultas.
- MS Relatórios só lê o Postgres; no diagrama, a seta é dupla.
- Keycloak não aparece no diagrama.
