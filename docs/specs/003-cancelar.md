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

Convenções: as mesmas da [002](002-agendar.md) ("médico novo", "paciente cadastrado", "horário livre", "daqui a Nh", "processada"). "Consulta AGENDADA de P" é uma consulta já processada. Onde há "o ADMIN", é o ADMIN do seed. Todo cenário que espera 404 prova antes que o endpoint existe: quem vai receber o 404 cancela com 200 uma consulta que pode cancelar (o paciente, a própria; o ADMIN, a de um paciente). Todo cenário de 401, 403 ou 404 sobre uma consulta existente confere, depois, que ela continua com o status anterior (lida pelo paciente dono). A regra "a consulta já começou" (422, também para o ADMIN) não tem cenário e2e: não há como criar uma AGENDADA no passado.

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
  Esquema do Cenário: O PACIENTE só cancela com 24h ou mais de antecedência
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
    Dado uma consulta AGENDADA de P com o médico A num horário livre, daqui a <antecedência>
    E <cancelador> a cancelou com 200
    Quando <quem> faz POST /consultas com <com> nesse mesmo horário
    Então depois de processada, a nova consulta está "AGENDADA"

    Exemplos:
      | cancelador | antecedência | quem                        | com                 |
      | P          | 48h          | outro paciente cadastrado Q | o médico A          |
      | P          | 48h          | o próprio P                 | outro médico novo B |
      | o ADMIN    | 3h           | outro paciente cadastrado Q | o médico A          |
      | o ADMIN    | 3h           | o próprio P                 | outro médico novo B |

  @E2E-003-04
  Esquema do Cenário: Consulta inexistente ou, para o paciente, de outro paciente dá 404, sem revelar que existe
    Dado a consulta <consulta>
    E <ator> já cancelou com 200 uma consulta que pode cancelar, o que prova que o endpoint funciona
    Quando <ator> faz POST /consultas/{id}/cancelar
    Então a resposta é 404
    E a consulta citada, se existe, continua com o mesmo status de antes, lida pelo dono

    Exemplos:
      | ator                                     | consulta                                    |
      | um paciente cadastrado, que não é o dono | de um uuid que nunca existiu                |
      | um paciente cadastrado, que não é o dono | AGENDADA de outro paciente, daqui a 48h     |
      | um paciente cadastrado, que não é o dono | já CANCELADA de outro paciente              |
      | um paciente cadastrado, que não é o dono | REJEITADA de outro paciente                 |
      | o ADMIN                                  | de um uuid que nunca existiu                |

  @E2E-003-05
  Esquema do Cenário: Só consulta AGENDADA pode ser cancelada
    Dado uma consulta <consulta>
    Quando <ator> faz POST /consultas/{id}/cancelar
    Então a resposta é 409
    E GET /consultas/{id}, lido pelo dono, continua com "status" "<status>"

    Exemplos:
      | ator    | consulta                                                       | status    |
      | P       | de P já CANCELADA por P (segundo cancelamento), daqui a 48h    | CANCELADA |
      | P       | de P REJEITADA por MEDICO_OCUPADO                              | REJEITADA |
      | P       | de P REJEITADA por MEDICO_NAO_ENCONTRADO                       | REJEITADA |
      | o ADMIN | de P já CANCELADA pelo ADMIN (segundo cancelamento), daqui a 3h | CANCELADA |
      | o ADMIN | de P já CANCELADA por P, daqui a 48h                           | CANCELADA |
      | o ADMIN | de P REJEITADA por MEDICO_NAO_ENCONTRADO                       | REJEITADA |

  @E2E-003-06
  Esquema do Cenário: Usuário MEDICO e quem não tem token não cancelam
    Dado uma consulta AGENDADA de P com o médico M, daqui a 48h
    Quando <ator> faz POST /consultas/{id}/cancelar
    Então a resposta é <status>
    E a consulta continua "AGENDADA", lida por P

    Exemplos:
      | ator                              | status |
      | o usuário MEDICO de M             | 403    |
      | outro usuário MEDICO, de outro médico | 403 |
      | ninguém (sem token)               | 401    |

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
  Esquema do Cenário: O papel é checado antes da existência da consulta, e o id deve ser UUID
    Dado <ator> que, quando for PACIENTE ou ADMIN, já cancelou com 200 uma consulta que pode cancelar
    Quando ele faz POST /consultas/<id>/cancelar
    Então a resposta é <status>

    Exemplos:
      | ator                   | id                        | status |
      | um usuário MEDICO      | um uuid que nunca existiu | 403    |
      | o ADMIN                | um uuid que nunca existiu | 404    |
      | um paciente cadastrado | um uuid que nunca existiu | 404    |
      | um paciente cadastrado | "não-é-uuid"              | 400    |
      | o ADMIN                | "não-é-uuid"              | 400    |

  @E2E-003-10
  Esquema do Cenário: O ADMIN cancela a consulta de qualquer paciente, sem limite de antecedência
    Dado uma consulta AGENDADA de P com o médico M, daqui a <antecedência>
    E a consulta já lida por P, o que a coloca no cache
    Quando o ADMIN faz POST /consultas/{id}/cancelar sem corpo
    Então a resposta é 200
    E o corpo é igual ao de GET /consultas/{id}, com "status" "CANCELADA" e "motivo" nulo
    E P faz GET /consultas/{id} e recebe 200 com "status" "CANCELADA"
    E a listagem de P que cobre o horário mostra a consulta como "CANCELADA"

    Exemplos:
      | antecedência |
      | 3h           |
      | 23h          |
      | 48h          |

  @E2E-003-11
  Cenário: Consulta a menos de 24h presa a um médico: o ADMIN cancela e consegue excluí-lo
    Dado uma consulta AGENDADA de P com o médico M, daqui a 3h
    E P faz POST /consultas/{id}/cancelar e recebe 422
    E o ADMIN faz DELETE /medicos/{id de M} e recebe 409
    Quando o ADMIN faz POST /consultas/{id}/cancelar
    Então a resposta é 200 com "status" "CANCELADA"
    E o ADMIN faz DELETE /medicos/{id de M} e recebe 204
```
