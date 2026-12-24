# Decisões

Vale para todas as specs. Se uma spec contradisser este arquivo, é erro: corrija um dos dois.

## Fluxo de trabalho
O dono do projeto delegou as decisões de negócio e os testes e2e a um agente PO, e a validação ao tech lead (também agente).

1. O PO escreve os cenários em Gherkin na spec e os testes e2e 1:1.
2. O tech lead valida os testes contra a spec e confirma que falham pelo motivo certo.
3. O agente dev implementa até a suíte inteira ficar verde, incluindo as fatias anteriores. Ele não altera os testes; teste errado volta ao PO.
4. PR da branch `feat/NNN-<fatia>` para `main`. O merge é do dono.

Fatias: 0 esqueleto, 1 cadastros, 2 agendar, 3 cancelar, 4 lembretes, 5 relatórios, 6 Cassandra + Grafana, 7 front Angular, 8 Kubernetes. As fatias 7 e 8 ainda não têm spec.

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
- Migrations com Flyway, em cada serviço que tem schema. O Flyway usa conexão própria, sem os limites de tempo do serviço.
- Todo serviço limita o tempo de espera pelo banco no `application.yml`. Banco parado ou pendurado dá 503 em até cerca de 10 s.
- Exclusão é sempre lógica (`ativo=false`). Unicidade vale só entre ativos.

## Logs e auditoria
- Logs dos quatro serviços e auditoria do MS Consultas vão para o Cassandra, pelo appender de `libs/`. Detalhes na [006](006-logs-auditoria.md).
- Cassandra fora do ar nunca afeta os serviços: os registros desse período são descartados.
- Logs ficam 30 dias; auditoria, 1 ano. A auditoria só guarda identificadores, sem dado pessoal.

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
| Agendar consulta | não | não | as próprias |
| Cancelar consulta | qualquer uma | não | as próprias, com 24h ou mais |
| Ler consultas | todas | a própria agenda | as próprias |
| Relatórios | sim | não | não |

## Convenções da API
- Erros em ProblemDetail (RFC 9457). 401 sem token válido; 403 sem o papel exigido.
- O papel é checado antes de buscar o recurso: 403 por papel vem antes de 404.
- 400 para JSON malformado, campo ausente, formato inválido, texto vazio ou só com espaços, ou campo desconhecido.
- 400 para id de URL ou parâmetro que não seja UUID válido.
- Datas em ISO-8601 com offset obrigatório (sem ele, 400), `timestamptz` no banco. Em query string, o `+` do offset vai como `%2B`. Anos de 0001 a 9999; fora disso, 400.
- Períodos: `de` inclusivo, `ate` exclusivo. Com os dois presentes, `de` deve ser anterior a `ate`; senão, 400.
- Paginação: `page` a partir de 0, `size` padrão 20, de 1 a 100. Fora dos limites, 400. Resposta: `content`, `page`, `size`, `totalElements`, `totalPages`.

## Testes e2e
- JUnit5 + RestAssured + Awaitility, contra o compose já no ar.
- Asserts só pela API pública e pelo WireMock, que faz o papel do Twilio. O teste pode configurar respostas do WireMock para o próprio telefone e deve removê-las no fim.
- Datas são sempre calculadas a partir do relógio, nunca fixas.
- Sem reset: cada teste cria seus usuários pela Admin API do Keycloak e usa dados e períodos únicos. Só o ADMIN é seed.
- O que o e2e não enxerga (concorrência, mensagem repetida, evict de cache) é testado no próprio serviço.
- Logs e auditoria têm verificação própria em `e2e/smoke/`, que lê o Cassandra e o Grafana.

## Desvios do diagrama
- MS Relatórios usa Redis; no diagrama, só o MS Consultas.
- Os quatro serviços gravam logs no Cassandra; no diagrama, só o MS Consultas.
- MS Relatórios só lê o Postgres; no diagrama, a seta é dupla.
- Keycloak não aparece no diagrama.
