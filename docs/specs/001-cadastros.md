# 001: Cadastros

## Objetivo
Manter especialidades, médicos e pacientes por REST síncrono no MS Consultas.

## Regras
- Especialidade: `nome` único, sem diferenciar maiúsculas.
- Médico: `crm` no formato `123456/UF`, com UF brasileira em maiúsculas, único. `keycloakUserId` único; não é conferido no Keycloak.
- Paciente: `cpf` com 11 dígitos e dígito verificador válido, único. `telefone` em E.164. Um cadastro ativo por `sub`.
- `cpf`, `crm` e `keycloakUserId` são imutáveis; enviá-los no PUT dá 400.
- Registro excluído dá 404 na leitura e na edição. O mesmo CPF, CRM, nome ou `sub` pode ser cadastrado de novo, com id novo.
- Especialidade usada por médico ativo não pode ser excluída: 409.
- Médico ou paciente com consulta AGENDADA futura não pode ser excluído: 409. Entra na [002](002-agendar.md), quando houver consultas.
- Excluir o cadastro não exclui o usuário do Keycloak.

## Contrato

| Endpoint | Acesso | Sucesso | Erros específicos |
|---|---|---|---|
| `POST /especialidades` | ADMIN | 201 | 409 nome duplicado |
| `GET /especialidades` | autenticado | 200 lista | |
| `PUT /especialidades/{id}` | ADMIN | 200 | 404, 409 nome duplicado |
| `DELETE /especialidades/{id}` | ADMIN | 204 | 404, 409 em uso |
| `POST /medicos` | ADMIN | 201 | 409 duplicado, 422 especialidade inexistente |
| `GET /medicos?especialidadeId=` | autenticado | 200 lista | |
| `GET /medicos/{id}` | autenticado | 200 | 404 |
| `PUT /medicos/{id}` | ADMIN | 200 | 404, 422 especialidade inexistente |
| `DELETE /medicos/{id}` | ADMIN | 204 | 404, 409 AGENDADA futura |
| `POST /pacientes/me` | PACIENTE | 201 | 409 CPF ou `sub` já cadastrado |
| `GET /pacientes/me` | PACIENTE | 200 | 404 |
| `PUT /pacientes/me` | PACIENTE | 200 | 404 |
| `DELETE /pacientes/me` | PACIENTE | 204 | 404, 409 AGENDADA futura |
| `GET /pacientes` | ADMIN | 200 paginado | |
| `GET /pacientes/{id}` | ADMIN | 200 | 404 |
| `PUT /pacientes/{id}` | ADMIN | 200 | 404 |
| `DELETE /pacientes/{id}` | ADMIN | 204 | 404, 409 AGENDADA futura |

Listas ordenadas por nome.

### Corpos
```jsonc
// Especialidade: POST e PUT
{"nome": "Cardiologia"}
// Médico: POST (no PUT, só nome e especialidadeId)
{"nome": "Ana Souza", "crm": "123456/SP", "especialidadeId": "<uuid>", "keycloakUserId": "<uuid>"}
// Médico: resposta
{"id": "<uuid>", "nome": "Ana Souza", "crm": "123456/SP", "especialidade": {"id": "<uuid>", "nome": "Cardiologia"}}
// Paciente: POST (no PUT, só nome e telefone); a resposta acrescenta id
{"nome": "João Lima", "cpf": "52998224725", "telefone": "+5511999990000"}
```
`keycloakUserId` só aparece nas respostas de `POST` e `PUT /medicos`, que são do ADMIN.

### Tabelas (schema `consultas`)
- `especialidade(id, nome, ativo)`
- `medico(id, nome, crm, especialidade_id, keycloak_user_id, ativo)`
- `paciente(id, sub, nome, cpf, telefone, ativo)`

Unicidade por índices parciais `where ativo`.

## Cenários
Cada cenário é um teste e2e; o identificador é a tag `@E2E-NNN-NN`. Um Esquema do Cenário é um teste parametrizado, com um caso por linha de Exemplos.

Convenções: nomes, CRM, CPF, telefone e `keycloakUserId` usados pelos testes são inéditos (gerados por teste, CPF com dígito verificador válido). "Usuário PACIENTE novo" e "usuário MEDICO novo" são criados pelo harness no Keycloak. Cada teste cria as próprias especialidades e médicos; as buscas nas listas são por id ou por nome inédito, nunca por posição ou total.

```gherkin
# language: pt
Funcionalidade: Cadastros de especialidades, médicos e pacientes

  # ---------- Especialidade ----------

  @E2E-001-01
  Cenário: ADMIN cria uma especialidade
    Quando o ADMIN faz POST /especialidades com {"nome": "Cardiologia <token>"}
    Então a resposta é 201
    E o corpo tem "id" e "nome" igual a "Cardiologia <token>"
    E GET /especialidades lista a especialidade com esse id

  @E2E-001-02
  Esquema do Cenário: Qualquer papel lê as especialidades, ordenadas por nome
    Dado duas especialidades criadas pelo ADMIN, "Alfa <token>" e "Beta <token>", nessa ordem inversa de criação
    Quando um usuário <papel> faz GET /especialidades
    Então a resposta é 200
    E a lista contém as duas especialidades
    E "Alfa <token>" aparece antes de "Beta <token>"

    Exemplos:
      | papel    |
      | ADMIN    |
      | MEDICO   |
      | PACIENTE |

  @E2E-001-03
  Esquema do Cenário: Nome de especialidade duplicado é recusado sem diferenciar maiúsculas
    Dado a especialidade "Neurologia <token>" criada pelo ADMIN
    Quando o ADMIN faz POST /especialidades com {"nome": "<nome>"}
    Então a resposta é 409

    Exemplos:
      | nome               |
      | Neurologia <token> |
      | NEUROLOGIA <token> |
      | neurologia <token> |

  @E2E-001-04
  Cenário: ADMIN renomeia uma especialidade
    Dado a especialidade "Ortopedia <token>" criada pelo ADMIN
    Quando o ADMIN faz PUT /especialidades/{id} com {"nome": "Traumatologia <token>"}
    Então a resposta é 200 com "nome" igual a "Traumatologia <token>"
    E GET /especialidades mostra "Traumatologia <token>" e não mostra "Ortopedia <token>" para esse id

  @E2E-001-05
  Cenário: Renomear para o nome de outra especialidade ativa é recusado
    Dado as especialidades "Pediatria <token>" e "Geriatria <token>" criadas pelo ADMIN
    Quando o ADMIN faz PUT na "Geriatria <token>" com {"nome": "PEDIATRIA <token>"}
    Então a resposta é 409

  @E2E-001-06
  Cenário: Excluir especialidade sem uso a remove e libera o nome
    Dado a especialidade "Dermatologia <token>" criada pelo ADMIN
    Quando o ADMIN faz DELETE /especialidades/{id}
    Então a resposta é 204
    E GET /especialidades não contém mais esse id
    E POST /especialidades com {"nome": "Dermatologia <token>"} responde 201 com um id diferente do anterior

  @E2E-001-07
  Cenário: Especialidade usada por médico ativo não pode ser excluída
    Dado um médico ativo cadastrado na especialidade "Urologia <token>"
    Quando o ADMIN faz DELETE /especialidades/{id}
    Então a resposta é 409
    Quando o ADMIN exclui o médico e repete o DELETE da especialidade
    Então a resposta é 204

  @E2E-001-08
  Esquema do Cenário: Especialidade inexistente ou já excluída dá 404; id que não é UUID dá 400
    Dado um id de especialidade <situação>
    Quando o ADMIN faz <operação> /especialidades/{id}
    Então a resposta é <status>

    Exemplos:
      | situação                    | operação                                       | status |
      | nunca existente (uuid novo) | PUT com {"nome": "Qualquer <token>"}           | 404    |
      | nunca existente (uuid novo) | DELETE                                         | 404    |
      | excluída pelo ADMIN         | PUT com {"nome": "Qualquer <token>"}           | 404    |
      | excluída pelo ADMIN         | DELETE                                         | 404    |
      | "não-é-uuid"                | PUT com {"nome": "Qualquer <token>"}           | 400    |
      | "não-é-uuid"                | DELETE                                         | 400    |

  @E2E-001-09
  Esquema do Cenário: Corpo inválido em especialidade dá 400
    Quando o ADMIN faz <operação> com o corpo <corpo>
    Então a resposta é 400

    Exemplos:
      | operação                    | corpo                                  |
      | POST /especialidades        | {}                                     |
      | POST /especialidades        | {"nome": ""}                           |
      | POST /especialidades        | {"nome": "   "}                        |
      | POST /especialidades        | {"nome": "X <token>", "extra": 1}      |
      | POST /especialidades        | {"nome": "X <token>"  (JSON malformado)|
      | PUT /especialidades/{id}    | {}                                     |
      | PUT /especialidades/{id}    | {"nome": "   "}                        |
      | PUT /especialidades/{id}    | {"nome": "X <token>", "extra": 1}      |

  @E2E-001-10
  Esquema do Cenário: Só o ADMIN escreve especialidades
    Dado uma especialidade existente criada pelo ADMIN
    Quando <ator> faz <operação>
    Então a resposta é <status>
    E a especialidade existente continua com o nome original

    Exemplos:
      | ator              | operação                                   | status |
      | um usuário MEDICO | POST /especialidades                       | 403    |
      | um usuário MEDICO | PUT /especialidades/{id}                   | 403    |
      | um usuário MEDICO | DELETE /especialidades/{id}                | 403    |
      | um PACIENTE       | POST /especialidades                       | 403    |
      | um PACIENTE       | PUT /especialidades/{id}                   | 403    |
      | um PACIENTE       | DELETE /especialidades/{id}                | 403    |
      | ninguém (sem token) | POST /especialidades                     | 401    |
      | ninguém (sem token) | GET /especialidades                      | 401    |

  # ---------- Médico ----------

  @E2E-001-11
  Cenário: ADMIN cadastra um médico e qualquer papel o lê sem o keycloakUserId
    Dado a especialidade "Cardiologia <token>" criada pelo ADMIN
    Quando o ADMIN faz POST /medicos com {"nome": "Ana Souza <token>", "crm": "<crm>", "especialidadeId": "<id>", "keycloakUserId": "<uuid>"}
    Então a resposta é 201
    E o corpo tem "id", "nome", "crm", "especialidade" {id, nome "Cardiologia <token>"} e "keycloakUserId"
    Quando um PACIENTE faz GET /medicos/{id}
    Então a resposta é 200 com os mesmos dados, sem o campo "keycloakUserId"

  @E2E-001-12
  Esquema do Cenário: Médico com CRM ou keycloakUserId já usado por médico ativo é recusado
    Dado um médico ativo com crm "<crm>" e keycloakUserId "<uuid>"
    Quando o ADMIN faz POST /medicos repetindo <campo> e usando valores inéditos nos demais
    Então a resposta é 409

    Exemplos:
      | campo          |
      | crm            |
      | keycloakUserId |

  @E2E-001-13
  Esquema do Cenário: Dados inválidos no cadastro de médico dão 400
    Quando o ADMIN faz POST /medicos com o campo <campo> igual a <valor> e os demais válidos
    Então a resposta é 400

    Exemplos:
      | campo          | valor                         |
      | crm            | "12345/SP"                    |
      | crm            | "1234567/SP"                  |
      | crm            | "123456SP"                    |
      | crm            | "ABCDEF/SP"                   |
      | crm            | "123456/XX" (UF inexistente)  |
      | crm            | "123456/sp" (UF minúscula)    |
      | nome           | "" (vazio)                    |
      | nome           | "   " (só espaços)            |
      | crm            | (ausente)                     |
      | nome           | (ausente)                     |
      | especialidadeId| "não-é-uuid"                  |
      | keycloakUserId | "não-é-uuid"                  |
      | extra          | 1 (campo desconhecido)        |

  @E2E-001-14
  Esquema do Cenário: Especialidade inexistente no médico dá 422
    Dado um uuid que não é de nenhuma especialidade
    Quando o ADMIN faz <operação> com esse uuid em "especialidadeId"
    Então a resposta é 422

    Exemplos:
      | operação                      |
      | POST /medicos                 |
      | PUT /medicos/{id} (médico existente) |

  @E2E-001-15
  Cenário: ADMIN edita nome e especialidade do médico, e a lista reflete na hora
    Dado o médico "Ana Souza <token>" na especialidade A e a especialidade B criadas pelo ADMIN
    E um GET /medicos?especialidadeId=A já feito, que lista o médico
    Quando o ADMIN faz PUT /medicos/{id} com {"nome": "Ana Lima <token>", "especialidadeId": "B"}
    Então a resposta é 200 com o novo nome, a especialidade B e o mesmo crm e "keycloakUserId"
    E GET /medicos?especialidadeId=A não contém mais o médico
    E GET /medicos?especialidadeId=B contém o médico com o nome "Ana Lima <token>"
    E GET /medicos/{id} devolve o novo nome e a especialidade B

  @E2E-001-16
  Esquema do Cenário: Campos imutáveis ou desconhecidos no PUT de médico dão 400
    Dado um médico cadastrado
    Quando o ADMIN faz PUT /medicos/{id} com o campo "<campo>" além de nome e especialidadeId válidos
    Então a resposta é 400
    E o médico continua com os dados originais

    Exemplos:
      | campo          |
      | crm            |
      | keycloakUserId |
      | extra          |

  @E2E-001-17
  Cenário: Listar médicos por especialidade, ordenados por nome
    Dado as especialidades A e B, os médicos "Zeca <token>" e "Ana <token>" na A (cadastrados nessa ordem) e "Beto <token>" na B
    Quando um PACIENTE faz GET /medicos?especialidadeId=A
    Então a resposta é 200
    E a lista tem exatamente "Ana <token>" e "Zeca <token>", nessa ordem
    E não contém "Beto <token>"

  @E2E-001-18
  Esquema do Cenário: Médico inexistente ou excluído dá 404; id que não é UUID dá 400
    Dado um id de médico <situação>
    Quando o ADMIN faz <operação> /medicos/{id}
    Então a resposta é <status>

    Exemplos:
      | situação                    | operação                                    | status |
      | nunca existente (uuid novo) | GET                                         | 404    |
      | nunca existente (uuid novo) | PUT com nome e especialidadeId válidos      | 404    |
      | nunca existente (uuid novo) | DELETE                                      | 404    |
      | excluído pelo ADMIN         | GET                                         | 404    |
      | excluído pelo ADMIN         | PUT com nome e especialidadeId válidos      | 404    |
      | excluído pelo ADMIN         | DELETE                                      | 404    |
      | "não-é-uuid"                | GET                                         | 400    |
      | "não-é-uuid"                | PUT com nome e especialidadeId válidos      | 400    |
      | "não-é-uuid"                | DELETE                                      | 400    |

  @E2E-001-19
  Cenário: Excluir médico o tira das leituras e libera CRM e keycloakUserId
    Dado um médico ativo com crm "<crm>" e keycloakUserId "<uuid>"
    Quando o ADMIN faz DELETE /medicos/{id}
    Então a resposta é 204
    E GET /medicos?especialidadeId=<especialidade> não contém o médico
    Quando o ADMIN faz POST /medicos com o mesmo crm e o mesmo keycloakUserId
    Então a resposta é 201 com um id diferente do excluído
    E o usuário no Keycloak do keycloakUserId continua existindo

  @E2E-001-20
  Esquema do Cenário: Só o ADMIN escreve médicos
    Dado um médico existente
    Quando <ator> faz <operação>
    Então a resposta é <status>
    E o médico existente continua com os dados originais

    Exemplos:
      | ator                | operação              | status |
      | um usuário MEDICO   | POST /medicos         | 403    |
      | um usuário MEDICO   | PUT /medicos/{id}     | 403    |
      | um usuário MEDICO   | DELETE /medicos/{id}  | 403    |
      | um PACIENTE         | POST /medicos         | 403    |
      | um PACIENTE         | PUT /medicos/{id}     | 403    |
      | um PACIENTE         | DELETE /medicos/{id}  | 403    |
      | ninguém (sem token) | GET /medicos/{id}     | 401    |
      | ninguém (sem token) | POST /medicos         | 401    |

  # ---------- Paciente ----------

  @E2E-001-21
  Cenário: PACIENTE cria e lê o próprio cadastro
    Dado um usuário PACIENTE novo, sem cadastro
    Quando ele faz POST /pacientes/me com {"nome": "João Lima <token>", "cpf": "<cpf>", "telefone": "+5511999990000"}
    Então a resposta é 201 com "id", "nome", "cpf" e "telefone" enviados
    E GET /pacientes/me responde 200 com os mesmos dados e o mesmo id

  @E2E-001-22
  Esquema do Cenário: CPF repetido ou segundo cadastro do mesmo usuário dá 409
    Dado um PACIENTE A já cadastrado com um CPF válido
    Quando <ator> faz POST /pacientes/me <com>
    Então a resposta é 409

    Exemplos:
      | ator                                    | com                                          |
      | o próprio PACIENTE A                    | com um CPF inédito                           |
      | um PACIENTE B novo, sem cadastro        | com o CPF do PACIENTE A                      |

  @E2E-001-23
  Esquema do Cenário: Dados inválidos no cadastro de paciente dão 400
    Dado um usuário PACIENTE novo, sem cadastro
    Quando ele faz POST /pacientes/me com o campo <campo> igual a <valor> e os demais válidos
    Então a resposta é 400
    E GET /pacientes/me continua respondendo 404

    Exemplos:
      | campo    | valor                              |
      | cpf      | "5299822472" (10 dígitos)          |
      | cpf      | "529982247250" (12 dígitos)        |
      | cpf      | "52998224726" (dígito errado)      |
      | cpf      | "529.982.247-25" (com máscara)     |
      | cpf      | "5299822472a" (letra)              |
      | cpf      | (ausente)                          |
      | telefone | "11999990000" (sem +55)            |
      | telefone | "+55 11 99999-0000" (com máscara)  |
      | telefone | (ausente)                          |
      | nome     | (ausente)                          |
      | nome     | "" (vazio)                         |
      | nome     | "   " (só espaços)                 |
      | extra    | 1 (campo desconhecido)             |

  @E2E-001-24
  Cenário: PACIENTE edita nome e telefone do próprio cadastro
    Dado um PACIENTE cadastrado
    Quando ele faz PUT /pacientes/me com {"nome": "João Novo <token>", "telefone": "+5521988887777"}
    Então a resposta é 200 com o novo nome, o novo telefone, o mesmo id e o mesmo cpf
    E GET /pacientes/me devolve os valores novos

  @E2E-001-25
  Esquema do Cenário: Campos imutáveis ou desconhecidos no PUT de paciente dão 400
    Dado um PACIENTE cadastrado
    Quando ele faz PUT /pacientes/me com o campo "<campo>" além de nome e telefone válidos
    Então a resposta é 400
    E GET /pacientes/me devolve os dados originais

    Exemplos:
      | campo |
      | cpf   |
      | sub   |
      | extra |

  @E2E-001-26
  Esquema do Cenário: Paciente sem cadastro recebe 404 em /pacientes/me
    Dado um usuário PACIENTE novo, sem cadastro
    Quando ele faz <operação> /pacientes/me
    Então a resposta é 404

    Exemplos:
      | operação                                          |
      | GET                                               |
      | PUT com nome e telefone válidos                   |
      | DELETE                                            |

  @E2E-001-27
  Cenário: Excluir o cadastro o apaga das leituras e permite recadastrar CPF e usuário
    Dado um PACIENTE cadastrado com o CPF C
    Quando ele faz DELETE /pacientes/me
    Então a resposta é 204
    E GET /pacientes/me responde 404
    E PUT /pacientes/me responde 404
    Quando o mesmo usuário faz POST /pacientes/me com o CPF C
    Então a resposta é 201 com um id diferente do excluído
    E o token do usuário continua válido (a conta no Keycloak não foi excluída)

  @E2E-001-28
  Esquema do Cenário: Só o próprio PACIENTE usa /pacientes/me
    Quando <ator> faz <operação>
    Então a resposta é 403

    Exemplos:
      | ator              | operação                  |
      | o ADMIN           | POST /pacientes/me        |
      | o ADMIN           | GET /pacientes/me         |
      | o ADMIN           | PUT /pacientes/me         |
      | o ADMIN           | DELETE /pacientes/me      |
      | um usuário MEDICO | POST /pacientes/me        |
      | um usuário MEDICO | GET /pacientes/me         |

  @E2E-001-29
  Cenário: ADMIN lê e edita qualquer paciente por id
    Dado um PACIENTE cadastrado
    Quando o ADMIN faz GET /pacientes/{id}
    Então a resposta é 200 com nome, cpf e telefone do paciente
    Quando o ADMIN faz PUT /pacientes/{id} com {"nome": "Editado <token>", "telefone": "+5531977776666"}
    Então a resposta é 200 com os valores novos
    E o próprio PACIENTE vê os valores novos em GET /pacientes/me

  @E2E-001-30
  Cenário: ADMIN exclui um paciente por id
    Dado um PACIENTE cadastrado
    Quando o ADMIN faz DELETE /pacientes/{id}
    Então a resposta é 204
    E GET /pacientes/{id} responde 404
    E GET /pacientes/me do paciente responde 404

  @E2E-001-31
  Esquema do Cenário: Paciente inexistente ou excluído dá 404 para o ADMIN; id que não é UUID dá 400
    Dado um id de paciente <situação>
    Quando o ADMIN faz <operação> /pacientes/{id}
    Então a resposta é <status>

    Exemplos:
      | situação                    | operação                                | status |
      | nunca existente (uuid novo) | GET                                     | 404    |
      | nunca existente (uuid novo) | PUT com nome e telefone válidos         | 404    |
      | nunca existente (uuid novo) | DELETE                                  | 404    |
      | excluído pelo ADMIN         | PUT com nome e telefone válidos         | 404    |
      | excluído pelo ADMIN         | DELETE                                  | 404    |
      | "não-é-uuid"                | GET                                     | 400    |
      | "não-é-uuid"                | PUT com nome e telefone válidos         | 400    |
      | "não-é-uuid"                | DELETE                                  | 400    |

  @E2E-001-32
  Cenário: ADMIN lista pacientes paginados
    Dado 3 pacientes cadastrados pelo teste
    Quando o ADMIN faz GET /pacientes?page=0&size=2
    Então a resposta é 200
    E "content" tem exatamente 2 itens
    E "page" é 0, "size" é 2, "totalElements" é no mínimo 3 e "totalPages" é o teto de "totalElements" dividido por 2
    Quando o ADMIN faz GET /pacientes?page=0&size=100
    Então "content" tem no máximo 100 itens e "size" é 100
    # A ordem por nome da lista global não é verificada: depende da collation do banco e dos nomes de outros testes.

  @E2E-001-33
  Esquema do Cenário: Só o ADMIN lê pacientes de outros
    Dado um PACIENTE B cadastrado
    Quando <ator> faz <operação>
    Então a resposta é <status>

    Exemplos:
      | ator                | operação                    | status |
      | o PACIENTE A        | GET /pacientes              | 403    |
      | o PACIENTE A        | GET /pacientes/{id do B}    | 403    |
      | o PACIENTE A        | PUT /pacientes/{id do B}    | 403    |
      | o PACIENTE A        | DELETE /pacientes/{id do B} | 403    |
      | um usuário MEDICO   | GET /pacientes              | 403    |
      | um usuário MEDICO   | GET /pacientes/{id do B}    | 403    |
      | ninguém (sem token) | GET /pacientes              | 401    |

  @E2E-001-34
  Esquema do Cenário: O papel é checado antes da existência do recurso
    Quando <ator> faz <operação>, com um uuid que nunca existiu
    Então a resposta é 403

    Exemplos:
      | ator              | operação                    |
      | um PACIENTE       | PUT /especialidades/{id}    |
      | um usuário MEDICO | DELETE /medicos/{id}        |
      | um usuário MEDICO | GET /pacientes/{id}         |
      | um PACIENTE       | DELETE /pacientes/{id}      |
```
