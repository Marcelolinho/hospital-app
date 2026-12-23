# 003: Cancelar

## Objetivo
O paciente cancela a própria consulta, e o ADMIN cancela qualquer uma. O resultado sai na hora, sem passar pelo comando Kafka.

## Regras
- Só AGENDADA que ainda não começou pode ser cancelada.
- O PACIENTE precisa de 24h ou mais de antecedência. Exatamente 24h é aceito.
- O ADMIN não tem limite de antecedência. Sem isso, as consultas de um médico que adoece ou sai do hospital ficariam presas, e ele não poderia ser excluído.
- As 24h são tempo decorrido, sem depender de fuso.
- O slot fica livre para médico e paciente assim que o cancelamento é gravado.
- A chave da consulta sai do Redis e o evento CANCELADA vai para `consultas.eventos`, após o commit.
- De dois cancelamentos simultâneos, um recebe 200 e o outro 409.

## Contrato
`POST /consultas/{id}/cancelar`, sem corpo, acesso PACIENTE e ADMIN. O gateway encaminha ao MS Consultas.

Verificações nesta ordem:

| Resposta | Quando |
|---|---|
| 403 | usuário sem o papel PACIENTE ou ADMIN |
| 404 | consulta inexistente ou ainda não processada; para o PACIENTE, também a de outro paciente |
| 409 | status diferente de AGENDADA |
| 422 | a consulta já começou; para o PACIENTE, também se faltam menos de 24h |
| 200 | cancelada; corpo igual ao de `GET /consultas/{id}` com status `CANCELADA` |

## Limite aceito
O paciente não é avisado quando o ADMIN cancela: ele só vê o status ao consultar. Se o lembrete já saiu, ele não é desfeito.

## Testes no serviço
Limite exato de 24h e consulta já começada, para os dois papéis (relógio fixo), e cancelamento simultâneo.

## Cenários
Cada cenário é um teste e2e; o identificador é a tag `@E2E-NNN-NN`. Um Esquema do Cenário é um teste parametrizado, com um caso por linha de Exemplos.

Convenções: as mesmas da [002](002-agendar.md) ("médico novo", "paciente cadastrado", "horário livre", "daqui a Nh", "processada"). "Consulta AGENDADA de P" é uma consulta já processada.

```gherkin
# language: pt
Funcionalidade: Cancelar consulta

  @E2E-003-01
  Cenário: Paciente cancela a própria consulta com antecedência
    Dado uma consulta AGENDADA de P com o médico M, daqui a 48h
    E a consulta já lida por P, o que a coloca no cache
    Quando P faz POST /consultas/{id}/cancelar sem corpo
    Então a resposta é 200
    E o corpo é igual ao de GET /consultas/{id}, com "status" "CANCELADA" e "motivo" nulo
    E GET /consultas/{id} responde 200 com "status" "CANCELADA"
    E a listagem de P que cobre o horário mostra a consulta como "CANCELADA"

  @E2E-003-02
  Esquema do Cenário: O cancelamento exige 24h ou mais de antecedência
    Dado uma consulta AGENDADA de P com o médico M, daqui a <antecedência>
    Quando P faz POST /consultas/{id}/cancelar
    Então a resposta é <status>
    E GET /consultas/{id} mostra "status" "<situação>"

    Exemplos:
      | antecedência | status | situação  |
      | 3h           | 422    | AGENDADA  |
      | 23h          | 422    | AGENDADA  |
      | 25h          | 200    | CANCELADA |

  @E2E-003-03
  Esquema do Cenário: Cancelar libera o horário do médico e do paciente
    Dado uma consulta AGENDADA de P com o médico A num horário livre, daqui a 48h
    E P a cancelou com 200
    Quando <quem> faz POST /consultas com <com> nesse mesmo horário
    Então depois de processada, a nova consulta está "AGENDADA"

    Exemplos:
      | quem                              | com                  |
      | outro paciente cadastrado Q       | o médico A           |
      | o próprio P                       | outro médico novo B  |

  @E2E-003-04
  Esquema do Cenário: Consulta inexistente ou de outro paciente dá 404, sem revelar que existe
    Dado a consulta <consulta>
    Quando um paciente cadastrado, que não é o dono, faz POST /consultas/{id}/cancelar
    Então a resposta é 404
    E a consulta do dono continua com o mesmo status de antes

    Exemplos:
      | consulta                                                |
      | de um uuid que nunca existiu                            |
      | AGENDADA de outro paciente, daqui a 48h                 |
      | já CANCELADA de outro paciente                          |
      | REJEITADA de outro paciente                             |

  @E2E-003-05
  Esquema do Cenário: Só consulta AGENDADA pode ser cancelada
    Dado uma consulta <consulta> do paciente P
    Quando P faz POST /consultas/{id}/cancelar
    Então a resposta é 409
    E GET /consultas/{id} continua com "status" "<status>"

    Exemplos:
      | consulta                                                         | status    |
      | já CANCELADA por P (segundo cancelamento)                        | CANCELADA |
      | REJEITADA por MEDICO_OCUPADO                                     | REJEITADA |
      | REJEITADA por MEDICO_NAO_ENCONTRADO                              | REJEITADA |

  @E2E-003-06
  Esquema do Cenário: Só o PACIENTE cancela
    Dado uma consulta AGENDADA de P com o médico M, daqui a 48h
    Quando <ator> faz POST /consultas/{id}/cancelar
    Então a resposta é <status>
    E a consulta continua "AGENDADA"

    Exemplos:
      | ator                  | status |
      | o ADMIN               | 403    |
      | o usuário MEDICO de M | 403    |
      | ninguém (sem token)   | 401    |

  @E2E-003-07
  Cenário: Cancelar a única consulta futura libera a exclusão do médico e do paciente
    Dado uma consulta AGENDADA de P com o médico M, daqui a 48h
    E o DELETE /medicos/{id de M} e o DELETE /pacientes/me de P respondendo 409
    Quando P cancela a consulta com 200
    E o ADMIN faz DELETE /medicos/{id de M}
    E P faz DELETE /pacientes/me
    Então as duas respostas são 204

  @E2E-003-08
  Cenário: O paciente continua dono das consultas de um cadastro excluído
    Dado uma consulta AGENDADA do usuário P, daqui a 48h, cancelada por P
    E P excluiu o cadastro e cadastrou-se de novo (id de cadastro diferente)
    Quando P faz GET /consultas/{id}
    Então a resposta é 200 com "status" "CANCELADA"
    E a listagem de P que cobre o horário inclui a consulta
    E outro paciente cadastrado faz GET da mesma consulta e recebe 404

  @E2E-003-09
  Esquema do Cenário: O papel é checado antes da existência da consulta
    Quando <ator> faz POST /consultas/<id>/cancelar
    Então a resposta é <status>

    Exemplos:
      | ator                  | id                        | status |
      | o ADMIN               | um uuid que nunca existiu | 403    |
      | um usuário MEDICO     | um uuid que nunca existiu | 403    |
      | um paciente cadastrado| um uuid que nunca existiu | 404    |
      | um paciente cadastrado| "não-é-uuid"              | 400    |
```
