# 005: Relatórios

## Objetivo
Dar ao ADMIN contagens de consultas por período, em JSON.

## Regras
- O período filtra pelo início da consulta, não pela data do pedido.
- `de` e `ate` são obrigatórios, e `de` deve ser anterior a `ate`; senão, 400.
- Por status: AGENDADA, REJEITADA e CANCELADA sempre aparecem, com zero se não houver.
- Por médico: conta só AGENDADA. Médico sem consulta no período não aparece. Médico excluído aparece.
- A especialidade é a atual do médico, não a da época da consulta.
- Leitura do schema `consultas` com usuário só de `SELECT`.

## Contrato

| Endpoint | Acesso |
|---|---|
| `GET /relatorios/consultas-por-status?de=&ate=` | ADMIN |
| `GET /relatorios/consultas-por-medico?de=&ate=` | ADMIN |

```jsonc
// consultas-por-status
{"de": "...", "ate": "...", "totais": {"AGENDADA": 12, "REJEITADA": 3, "CANCELADA": 2}}
// consultas-por-medico, do maior total para o menor, depois por nome
{"de": "...", "ate": "...", "medicos": [
  {"medicoId": "<uuid>", "nome": "Ana Souza", "especialidade": "Cardiologia", "total": 7}
]}
```

### Cache Redis
- Chave: tipo + `de` + `ate`, convertidos para UTC. TTL de 60s por env (`RELATORIO_CACHE_TTL`).
- Só expira por TTL: o relatório pode estar até 60s atrasado.
- O papel ADMIN é checado antes de ler o cache.

## Notas para o e2e
Cada teste usa um período futuro único e só pede o relatório depois que suas consultas foram processadas.

## Cenários
Cada cenário é um teste e2e; o identificador é a tag `@E2E-NNN-NN`. Um Esquema do Cenário é um teste parametrizado, com um caso por linha de Exemplos.

Convenções:
- Termos da [002](002-agendar.md): "médico novo", "paciente cadastrado", "horário livre", "processada". Aqui os horários ficam sempre dentro do "período do teste": uma janela futura, exclusiva do teste, que nenhum outro teste usa. Por isso as contagens são exatas.
- O relatório só é pedido depois que todas as consultas do teste foram processadas e, no caso de cancelamento, depois do 200 do cancelamento. Cada teste pede cada relatório uma única vez por período, para não cair no cache de 60 s.
- Consultas REJEITADA do teste usam um médico que nunca existiu, com início dentro do período.

```gherkin
# language: pt
Funcionalidade: Relatórios de consultas por período

  @E2E-005-01
  Cenário: Consultas por status no período
    Dado, no período do teste, 2 consultas AGENDADA, 1 REJEITADA e 1 CANCELADA
    Quando o ADMIN faz GET /relatorios/consultas-por-status com de e ate cobrindo o período
    Então a resposta é 200
    E "de" e "ate" correspondem ao pedido
    E "totais" é {"AGENDADA": 2, "REJEITADA": 1, "CANCELADA": 1}

  @E2E-005-02
  Esquema do Cenário: Período sem consultas
    Dado um período futuro sem nenhuma consulta
    Quando o ADMIN faz GET /relatorios/<relatório> sobre esse período
    Então a resposta é 200
    E <corpo>

    Exemplos:
      | relatório            | corpo                                                           |
      | consultas-por-status | "totais" é {"AGENDADA": 0, "REJEITADA": 0, "CANCELADA": 0}      |
      | consultas-por-medico | "medicos" é uma lista vazia                                     |

  @E2E-005-03
  Esquema do Cenário: O período filtra pelo início da consulta, com de inclusivo e ate exclusivo
    Dado um médico novo com consultas AGENDADA nos horários S1, S2 e S3, todos do período do teste
    E uma quarta consulta AGENDADA do mesmo médico no horário S4, depois de S3
    Quando o ADMIN faz GET /relatorios/<relatório> com de=S1 e ate=S3
    Então <resultado>

    Exemplos:
      | relatório            | resultado                                                    |
      | consultas-por-status | "totais.AGENDADA" é 2 (S1 e S2; S3 e S4 ficam de fora)       |
      | consultas-por-medico | o médico aparece com "total" 2                               |

  @E2E-005-04
  Cenário: O relatório por médico conta só as AGENDADA
    Dado, no período do teste, o médico A com 2 AGENDADA e 1 CANCELADA, o médico B só com 1 CANCELADA e o médico C com 1 AGENDADA
    Quando o ADMIN faz GET /relatorios/consultas-por-medico sobre o período
    Então "medicos" tem exatamente A com "total" 2 e C com "total" 1
    E B não aparece

  @E2E-005-05
  Cenário: Médicos vêm do maior total para o menor, e empates por nome
    Dado, no período do teste, os médicos "Carla <token>" com 1 AGENDADA, "Beto <token>" com 1 AGENDADA e "Zélia <token>" com 2 AGENDADA, cadastrados nessa ordem
    Quando o ADMIN faz GET /relatorios/consultas-por-medico sobre o período
    Então "medicos" é, nessa ordem, "Zélia <token>" (2), "Beto <token>" (1), "Carla <token>" (1)

  @E2E-005-06
  Cenário: Cada item do relatório por médico traz id, nome, especialidade e total
    Dado um médico novo "Ana Souza <token>" da especialidade "Cardiologia <token>" com 1 AGENDADA no período do teste
    Quando o ADMIN faz GET /relatorios/consultas-por-medico sobre o período
    Então "medicos" tem 1 item com "medicoId" do médico, "nome" "Ana Souza <token>", "especialidade" "Cardiologia <token>" e "total" 1
    E "de" e "ate" correspondem ao pedido

  @E2E-005-07
  Cenário: O relatório usa a especialidade atual do médico
    Dado um médico novo da especialidade "Cardiologia <token>" com 1 AGENDADA no período do teste
    E o ADMIN trocou a especialidade do médico para "Neurologia <token>" com PUT /medicos/{id}
    Quando o ADMIN faz GET /relatorios/consultas-por-medico sobre o período
    Então o item do médico tem "especialidade" "Neurologia <token>"

  @E2E-005-08
  Esquema do Cenário: Período inválido dá 400
    Quando o ADMIN faz GET /relatorios/<relatório>?<query>
    Então a resposta é 400

    Exemplos:
      | relatório            | query                                                                   |
      | consultas-por-status | ate=2040-01-02T00:00:00-03:00 (sem de)                                  |
      | consultas-por-status | de=2040-01-01T00:00:00-03:00 (sem ate)                                  |
      | consultas-por-status | de=2040-01-02T00:00:00-03:00&ate=2040-01-01T00:00:00-03:00 (de depois de ate) |
      | consultas-por-status | de=2040-01-01T00:00:00-03:00&ate=2040-01-01T00:00:00-03:00 (de igual a ate)    |
      | consultas-por-status | de=ontem&ate=hoje                                                       |
      | consultas-por-medico | ate=2040-01-02T00:00:00-03:00 (sem de)                                  |
      | consultas-por-medico | de=2040-01-01T00:00:00-03:00 (sem ate)                                  |
      | consultas-por-medico | de=2040-01-02T00:00:00-03:00&ate=2040-01-01T00:00:00-03:00 (de depois de ate) |
      | consultas-por-medico | de=2040-01-01T00:00:00-03:00&ate=2040-01-01T00:00:00-03:00 (de igual a ate)    |
      | consultas-por-medico | de=ontem&ate=hoje                                                       |

  @E2E-005-09
  Esquema do Cenário: Só o ADMIN vê relatórios, mesmo com o resultado em cache
    Dado que o ADMIN já pediu o mesmo relatório sobre o período do teste, o que o coloca no cache
    Quando <ator> faz GET /relatorios/<relatório> com o mesmo período
    Então a resposta é <status>

    Exemplos:
      | ator                | relatório            | status |
      | um usuário MEDICO   | consultas-por-status | 403    |
      | um usuário MEDICO   | consultas-por-medico | 403    |
      | um PACIENTE         | consultas-por-status | 403    |
      | um PACIENTE         | consultas-por-medico | 403    |
      | ninguém (sem token) | consultas-por-status | 401    |
      | ninguém (sem token) | consultas-por-medico | 401    |
```
