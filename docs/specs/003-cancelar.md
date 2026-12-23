# 003: Cancelar

## Objetivo
O paciente cancela a própria consulta e recebe o resultado na hora, sem passar pelo comando Kafka.

## Regras
- Só AGENDADA pode ser cancelada, com 24h ou mais de antecedência. Exatamente 24h é aceito.
- As 24h são tempo decorrido, sem depender de fuso.
- O slot fica livre para médico e paciente assim que o cancelamento é gravado.
- A chave da consulta sai do Redis e o evento CANCELADA vai para `consultas.eventos`, após o commit.
- De dois cancelamentos simultâneos, um recebe 200 e o outro 409.

## Contrato
`POST /consultas/{id}/cancelar`, sem corpo, acesso PACIENTE. O gateway encaminha ao MS Consultas.

Verificações nesta ordem:

| Resposta | Quando |
|---|---|
| 404 | consulta inexistente ou ainda não processada |
| 403 | consulta de outro paciente |
| 409 | status diferente de AGENDADA |
| 422 | faltam menos de 24h, ou a consulta já passou |
| 200 | cancelada; corpo igual ao de `GET /consultas/{id}` com status `CANCELADA` |

## Ponto a confirmar
Aqui a consulta alheia dá 403, como decidido no grill-me. No `GET /consultas/{id}` ela dá 404, para não revelar que existe. O 403 revela. Se a intenção é esconder, trocar por 404 aqui.

## Testes no serviço
Limite exato de 24h (relógio fixo) e cancelamento simultâneo.

## Cenários
Aguardando o usuário.
