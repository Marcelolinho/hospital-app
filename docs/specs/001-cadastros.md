# 001: Cadastros

## Objetivo
Manter especialidades, médicos e pacientes por REST síncrono no MS Consultas.

## Regras
- Especialidade: `nome` único, sem diferenciar maiúsculas.
- Médico: `crm` no formato `123456/UF`, único. `keycloakUserId` único; não é conferido no Keycloak.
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
Aguardando o usuário.
