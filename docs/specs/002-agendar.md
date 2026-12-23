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

A listagem ordena por início, inclui todos os status e segue o escopo por papel. `de` e `ate` são opcionais.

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
Aguardando o usuário.
