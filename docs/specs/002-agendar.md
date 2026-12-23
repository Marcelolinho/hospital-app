# 002: Agendar e consultar

## Objetivo
O paciente pede uma consulta, o pedido passa pelo Kafka e o resultado aparece no GET.

## Fluxo
1. `POST /consultas` chega ao gateway, que valida token, papel e forma do JSON.
2. O gateway gera o `id`, publica em `consultas.comandos` e, após a confirmação do Kafka, responde 202.
3. O MS Consultas consome, valida, grava AGENDADA ou REJEITADA e publica em `consultas.eventos`.
4. O cliente consulta `GET /consultas/{id}`: 404 até o passo 3 terminar, 200 depois.

## Regras
- A consulta dura 30 minutos e começa em :00 ou :30, sem segundos, no fuso America/Sao_Paulo.
- O gateway não aplica regra de domínio. O MS Consultas para no primeiro motivo, nesta ordem:

| Motivo | Quando |
|---|---|
| `SLOT_INVALIDO` | início fora de :00/:30 |
| `DATA_NO_PASSADO` | início não é futuro no momento do processamento |
| `PACIENTE_NAO_CADASTRADO` | `sub` sem paciente ativo |
| `MEDICO_NAO_ENCONTRADO` | médico nunca existiu |
| `MEDICO_INATIVO` | médico excluído |
| `MEDICO_OCUPADO` | médico já tem AGENDADA no slot |
| `PACIENTE_OCUPADO` | paciente já tem AGENDADA no slot |

- REJEITADA e CANCELADA não ocupam o slot.
- Conflito garantido por índices únicos parciais `(medico_id, inicio)` e `(paciente_id, inicio)` onde status = AGENDADA. A violação do índice vira REJEITADA.
- Agendar e excluir médico ou paciente disputam lock na mesma linha, para não sobrar AGENDADA futura de um excluído.
- Comando com `id` já gravado é ignorado.
- Comando que falha repetidamente vai para `consultas.comandos.dlt`; o GET continua em 404.
- "As próprias" consultas do paciente são as do seu `sub`, inclusive de um cadastro anterior excluído.

## Contrato

| Endpoint | Acesso | Sucesso | Erros específicos |
|---|---|---|---|
| `POST /consultas` | PACIENTE | 202 | 400 forma, 503 Kafka indisponível |
| `GET /consultas/{id}` | autenticado | 200 | 404 não processada, inexistente ou de outro usuário |
| `GET /consultas?de=&ate=&page=&size=` | autenticado | 200 paginado | 400 |

A listagem ordena por início, inclui todos os status e segue o escopo por papel. A agenda do médico inclui as REJEITADA que o citam. Usuário MEDICO sem cadastro ativo recebe lista vazia. `de` e `ate` são opcionais.

```jsonc
// POST /consultas
{"medicoId": "<uuid>", "inicio": "2027-03-10T14:30:00-03:00"}
// 202
{"id": "<uuid>", "status": "SOLICITADA"}
// GET /consultas/{id}; pacienteId é null se o paciente não tem cadastro
{"id": "<uuid>", "medicoId": "<uuid>", "pacienteId": "<uuid>", "inicio": "2027-03-10T14:30:00-03:00",
 "status": "REJEITADA", "motivo": "MEDICO_OCUPADO"}
```
`motivo` é null quando não é REJEITADA. SOLICITADA só existe na resposta 202, nunca no banco.

### Tópicos (chave = id da consulta)
```jsonc
// consultas.comandos
{"id": "<uuid>", "medicoId": "<uuid>", "pacienteSub": "<uuid>", "inicio": "...", "solicitadoEm": "..."}
// consultas.eventos
{"id": "<uuid>", "tipo": "AGENDADA | REJEITADA | CANCELADA", "motivo": null, "ocorridoEm": "..."}
```
O evento sai depois do commit. Se o serviço cair entre os dois, o evento se perde. É aceito enquanto não houver consumidor; quando houver, usar outbox.

### Tabela (schema `consultas`)
`consulta(id, medico_id, paciente_id null, paciente_sub, inicio, status, motivo null, criada_em)`

`medico_id` não tem FK, porque REJEITADA pode citar um médico inexistente.

### Cache Redis
- `GET /consultas/{id}` e `GET /medicos`, TTL de 10 minutos por env.
- A permissão é checada depois de ler o cache, em toda requisição. 404 não é cacheado.
- Escrita em consulta remove a chave dela. Escrita em médico ou especialidade remove as listas de médicos. Sempre após o commit.

## Também nesta fatia
409 ao excluir médico ou paciente com AGENDADA futura ([001](001-cadastros.md)).

## Testes no serviço
Dois comandos simultâneos para o mesmo slot, comando repetido, dead-letter e evict do cache.

## Cenários
Cada cenário é um teste e2e; o identificador é a tag `@E2E-NNN-NN`. Um Esquema do Cenário é um teste parametrizado, com um caso por linha de Exemplos.

Convenções:
- "Médico novo": criado pelo ADMIN, com especialidade e CRM inéditos. "Paciente cadastrado": usuário PACIENTE novo, com cadastro de CPF e telefone inéditos.
- "Horário livre": início futuro, no fuso America/Sao_Paulo, em :00 ou :30, exclusivo do teste (nenhum outro teste usa o mesmo médico ou paciente nesse horário). "Daqui a Nh" significa o primeiro horário livre depois de agora + N horas.
- "Dia futuro exclusivo": dia sorteado por teste numa faixa ampla de anos distantes (por exemplo, de 2100 a 2999), para não colidir com outros testes nem com execuções anteriores, já que o ambiente nunca é resetado. Todas as datas dos cenários são calculadas a partir do relógio ou sorteadas assim; nenhuma é fixa.
- "Processada": o teste repete GET /consultas/{id} até sair do 404 (Awaitility, limite de 30 s). Antes disso, nada é afirmado sobre o GET.

```gherkin
# language: pt
Funcionalidade: Agendar e consultar consultas

  @E2E-002-01
  Esquema do Cenário: Paciente agenda uma consulta e ela fica AGENDADA
    Dado um paciente cadastrado e um médico novo
    Quando o paciente faz POST /consultas com o médico e um horário livre daqui a 48h terminando em <minuto>
    Então a resposta é 202 com "id" e "status" "SOLICITADA"
    E depois de processada, GET /consultas/{id} responde 200
    E o corpo tem "medicoId" do médico, "pacienteId" do cadastro do paciente, o "inicio" pedido (mesmo instante), "status" "AGENDADA" e "motivo" nulo

    Exemplos:
      | minuto |
      | :00    |
      | :30    |

  @E2E-002-02
  Esquema do Cenário: O horário é avaliado no fuso America/Sao_Paulo, qualquer que seja o offset enviado
    Dado um paciente cadastrado e um médico novo
    Quando o paciente faz POST /consultas com o início de um dia futuro exclusivo às 14:30 em São Paulo, expresso com o offset <offset>
    Então a resposta é 202
    E depois de processada, a consulta tem "status" "AGENDADA"
    E o "inicio" devolvido é o mesmo instante pedido

    Exemplos:
      | offset   | horário escrito no pedido                   |
      | -03:00   | 14:30 do dia                                |
      | Z        | 17:30 do dia (UTC)                          |
      | +09:45   | 03:15 do dia seguinte (mesmo instante)      |

  @E2E-002-03
  Cenário: O mesmo médico atende horários consecutivos
    Dado dois pacientes cadastrados e um médico novo
    Quando o primeiro paciente agenda às 10:00 e o segundo às 10:30 do mesmo dia, ambos com o médico
    Então as duas consultas, depois de processadas, estão "AGENDADA"

  @E2E-002-04
  Esquema do Cenário: Pedido que viola uma regra de domínio é aceito (202) e depois fica REJEITADA com o motivo
    Dado <situação>
    Quando o paciente faz POST /consultas com <pedido>
    Então a resposta é 202 com "status" "SOLICITADA"
    E depois de processada, GET /consultas/{id} responde 200 com "status" "REJEITADA" e "motivo" "<motivo>"
    E "pacienteId" é <pacienteId>

    Exemplos:
      | situação                                           | pedido                                         | motivo                  | pacienteId            |
      | paciente cadastrado, médico novo                   | início daqui a 48h em :15                      | SLOT_INVALIDO           | o id do cadastro      |
      | paciente cadastrado, médico novo                   | início daqui a 48h em :45                      | SLOT_INVALIDO           | o id do cadastro      |
      | paciente cadastrado, médico novo                   | início daqui a 48h em :30:15 (com segundos)    | SLOT_INVALIDO           | o id do cadastro      |
      | paciente cadastrado, médico novo                   | início ontem às 10:00                          | DATA_NO_PASSADO         | o id do cadastro      |
      | usuário PACIENTE novo, sem cadastro                | médico novo, horário livre daqui a 48h         | PACIENTE_NAO_CADASTRADO | nulo                  |
      | paciente que cadastrou e depois excluiu o cadastro | médico novo, horário livre daqui a 48h         | PACIENTE_NAO_CADASTRADO | nulo                  |
      | paciente cadastrado                                | um medicoId que nunca existiu, horário livre   | MEDICO_NAO_ENCONTRADO   | o id do cadastro      |
      | paciente cadastrado, médico excluído pelo ADMIN    | o médico excluído, horário livre daqui a 48h   | MEDICO_INATIVO          | o id do cadastro      |

  @E2E-002-05
  Cenário: Médico já ocupado no horário rejeita o segundo paciente
    Dado dois pacientes cadastrados e um médico novo
    E o primeiro paciente com consulta AGENDADA com o médico num horário livre
    Quando o segundo paciente faz POST /consultas com o mesmo médico e o mesmo horário
    Então depois de processada, a consulta do segundo está "REJEITADA" com "motivo" "MEDICO_OCUPADO"
    E a consulta do primeiro continua "AGENDADA"

  @E2E-002-06
  Cenário: Paciente já ocupado no horário é rejeitado, e a rejeição não ocupa o horário do outro médico
    Dado um paciente P e um paciente Q cadastrados, e os médicos novos A e B
    E P com consulta AGENDADA com o médico A num horário livre
    Quando P faz POST /consultas com o médico B no mesmo horário
    Então depois de processada, a consulta de P com B está "REJEITADA" com "motivo" "PACIENTE_OCUPADO"
    Quando Q faz POST /consultas com o médico B no mesmo horário
    Então depois de processada, a consulta de Q está "AGENDADA"

  @E2E-002-07
  Esquema do Cenário: Com várias violações, vale o primeiro motivo da ordem de precedência
    Dado um pedido que viola <violações>
    Quando o pedido é enviado por POST /consultas
    Então depois de processada, a consulta está "REJEITADA" com "motivo" "<motivo>"

    Exemplos:
      | violações                                                              | motivo                  |
      | início em :15 e no passado                                             | SLOT_INVALIDO           |
      | início no passado (em :00) e paciente sem cadastro                     | DATA_NO_PASSADO         |
      | paciente sem cadastro e médico que nunca existiu                       | PACIENTE_NAO_CADASTRADO |
      | médico ocupado e paciente ocupado no mesmo horário                     | MEDICO_OCUPADO          |

  @E2E-002-08
  Esquema do Cenário: Forma inválida do pedido é recusada na hora pelo gateway
    Dado um paciente cadastrado
    Quando ele faz POST /consultas com o corpo <corpo>
    Então a resposta é 400

    Exemplos:
      | corpo                                                                    |
      | {"inicio": "<horário livre>"} (sem medicoId)                             |
      | {"medicoId": "<uuid>"} (sem inicio)                                      |
      | {"medicoId": "não-é-uuid", "inicio": "<horário livre>"}                  |
      | {"medicoId": "<uuid>", "inicio": "amanhã às 10"}                         |
      | {"medicoId": "<uuid>", "inicio": "<horário livre>", "extra": 1}          |
      | {"medicoId": "<uuid>", "inicio": "<horário livre>"  (JSON malformado)    |
      | {"medicoId": "<uuid>", "inicio": "<horário livre sem offset, ex.: 2100-03-10T14:30:00>"} |
      | (corpo vazio)                                                            |

  @E2E-002-09
  Esquema do Cenário: Só o PACIENTE agenda
    Dado um médico novo
    Quando <ator> faz POST /consultas com um pedido bem formado
    Então a resposta é <status>

    Exemplos:
      | ator                | status |
      | o ADMIN             | 403    |
      | um usuário MEDICO   | 403    |
      | ninguém (sem token) | 401    |

  @E2E-002-10
  Esquema do Cenário: Quem pode ler uma consulta
    Dado uma consulta AGENDADA do paciente P com o médico M (usuário MEDICO com cadastro de médico apontando para o sub dele)
    E a consulta já lida por P, o que a coloca no cache
    Quando <leitor> faz GET /consultas/{id}
    Então a resposta é <status>

    Exemplos:
      | leitor                                         | status |
      | o paciente P                                   | 200    |
      | outro paciente cadastrado Q                    | 404    |
      | o usuário do médico M                          | 200    |
      | outro usuário MEDICO, de outro médico          | 404    |
      | o ADMIN                                        | 200    |

  @E2E-002-11
  Esquema do Cenário: Consulta inexistente ou sem token
    Quando <ator> faz GET /consultas/<id>
    Então a resposta é <status>

    Exemplos:
      | ator                | id                      | status |
      | um paciente         | um uuid que nunca existiu | 404  |
      | o ADMIN             | um uuid que nunca existiu | 404  |
      | um paciente         | "não-é-uuid"            | 400    |
      | o ADMIN             | "não-é-uuid"            | 400    |
      | ninguém (sem token) | um uuid qualquer        | 401    |

  @E2E-002-12
  Cenário: Paciente lista só as próprias consultas, ordenadas por início, com todos os status
    Dado o paciente P com uma consulta AGENDADA às 11:00 e uma REJEITADA (médico inexistente) às 09:00 de um dia futuro exclusivo
    E o paciente Q com uma consulta AGENDADA às 10:00 desse mesmo dia
    Quando P faz GET /consultas com de e ate cobrindo só esse dia
    Então a resposta é 200
    E "content" tem exatamente 2 itens, a REJEITADA (09:00) e depois a AGENDADA (11:00)
    E nenhum item é a consulta de Q

  @E2E-002-13
  Cenário: Filtros de e ate: de inclusivo, ate exclusivo, ambos opcionais
    Dado o paciente P com consultas AGENDADA nos horários S1 < S2 < S3, todos futuros e exclusivos
    Quando P lista com de=S1 e ate=S3
    Então "content" tem S1 e S2, nessa ordem, e não tem S3
    Quando P lista só com ate=S2
    Então "content" tem exatamente S1
    Quando P lista só com de=S2
    Então "content" tem S2 e S3, nessa ordem
    Quando P lista sem de nem ate
    Então "content" tem S1, S2 e S3, nessa ordem

  @E2E-002-14
  Cenário: A listagem é paginada
    Dado o paciente P com 3 consultas AGENDADA em horários futuros distintos
    Quando P faz GET /consultas?page=0&size=2
    Então "content" tem 2 itens, "page" é 0, "size" é 2, "totalElements" é 3 e "totalPages" é 2
    Quando P faz GET /consultas?page=1&size=2
    Então "content" tem 1 item, o de maior início, e "page" é 1

  @E2E-002-15
  Cenário: Médico lista só a própria agenda
    Dado o médico M1 (com usuário MEDICO) e o médico M2 (com outro usuário MEDICO), cada um com uma consulta AGENDADA no mesmo dia futuro exclusivo
    E um segundo paciente cuja consulta com M1 no mesmo horário ficou REJEITADA por MEDICO_OCUPADO
    Quando o usuário de M1 faz GET /consultas com de e ate cobrindo esse dia
    Então "content" tem exatamente a AGENDADA e a REJEITADA que citam M1, ordenadas por início
    E nenhuma consulta de M2 aparece

  @E2E-002-19
  Cenário: Usuário MEDICO sem cadastro de médico recebe lista vazia
    Dado um usuário MEDICO novo, sem cadastro de médico ativo
    E consultas AGENDADA de outros médicos no dia futuro exclusivo
    Quando ele faz GET /consultas com de e ate cobrindo esse dia
    Então a resposta é 200
    E "content" é vazio e "totalElements" é 0

  @E2E-002-16
  Cenário: ADMIN lista as consultas de todos
    Dado duas consultas AGENDADA de pacientes diferentes com médicos diferentes, no mesmo dia futuro exclusivo
    Quando o ADMIN faz GET /consultas com de e ate cobrindo esse dia
    Então "content" tem exatamente essas duas consultas, ordenadas por início

  @E2E-002-17
  Esquema do Cenário: Parâmetros inválidos ou ausência de token na listagem
    Quando <ator> faz GET /consultas<query>
    Então a resposta é <status>

    Exemplos:
      | ator                | query         | status |
      | um paciente         | ?de=ontem     | 400    |
      | um paciente         | ?ate=ontem    | 400    |
      | um paciente         | ?de=<t>&ate=<t - 1 dia> (de depois de ate), com <t> em UTC e o + do offset como %2B | 400 |
      | um paciente         | ?de=<t>&ate=<t> (de igual a ate)  | 400    |
      | um paciente         | ?size=0       | 400    |
      | um paciente         | ?size=101     | 400    |
      | um paciente         | ?page=-1      | 400    |
      | um paciente         | ?size=abc     | 400    |
      | ninguém (sem token) |               | 401    |

  @E2E-002-18
  Esquema do Cenário: Não se exclui médico nem paciente com consulta AGENDADA futura
    Dado uma consulta AGENDADA futura do paciente P com o médico M
    Quando o ADMIN ou o próprio paciente faz <operação>
    Então a resposta é 409
    E a consulta continua "AGENDADA"
    E o médico e o paciente continuam legíveis (GET responde 200)

    Exemplos:
      | operação                    |
      | DELETE /medicos/{id de M}   |
      | DELETE /pacientes/me (P)    |
      | DELETE /pacientes/{id de P} |
```
