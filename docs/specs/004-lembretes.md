# 004: Lembretes

## Objetivo
Enviar um SMS pelo Twilio antes de cada consulta agendada.

## Regras
- A cada ciclo, o MS Lembretes busca consultas AGENDADA com início entre agora e agora + antecedência, ainda sem lembrete.
- Para cada uma, envia o SMS e grava o lembrete. Consulta com lembrete gravado não recebe outro.
- Consulta marcada já dentro da janela recebe o SMS no ciclo seguinte.
- Falha do Twilio (timeout, 4xx ou 5xx) não grava lembrete. Tenta no próximo ciclo, até o início da consulta.
- A falha de um envio não impede os demais do ciclo.
- Usa o telefone atual do cadastro.
- Telefone e corpo do SMS não vão para o log.

## Limites aceitos
- Se o serviço cair entre o envio e a gravação, ou se o Twilio aceitar e a resposta se perder, o paciente recebe dois SMS.
- Um número inválido é tentado em todo ciclo até a consulta começar.
- Uma única réplica. Com mais de uma, o envio duplicaria; resolver antes da fatia 8.

## Contrato
Sem API pública, só health check.

| Variável | Padrão | No compose |
|---|---|---|
| `LEMBRETE_INTERVALO` | 60s | 5s |
| `LEMBRETE_ANTECEDENCIA` | 24h | 24h |
| `TWILIO_BASE_URL` | `https://api.twilio.com` | WireMock |
| `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM` | obrigatórias | valores falsos |

Chamada ao Twilio: `POST /2010-04-01/Accounts/{sid}/Messages.json`, Basic auth, formulário com `To`, `From` e `Body`. Sucesso é 201.

Texto, no fuso America/Sao_Paulo:
```
Lembrete: consulta com Ana Souza (Cardiologia) em 10/03/2027 às 14:30.
```

### Tabela (schema `lembretes`)
`lembrete(consulta_id PK, enviado_em, twilio_sid)`

## Notas para o e2e
- O WireMock publica porta em `127.0.0.1`. Cada teste usa um telefone único para achar seus SMS.
- Consulta a mais de 24h: o teste espera alguns ciclos e confere que nada foi enviado.
- Consulta cancelada não é testável por e2e: só se cancela com 24h ou mais, fora da janela. Fica no teste do serviço.

## Testes no serviço
Consulta cancelada, limites da janela e falha isolada dentro do ciclo.

## Cenários
Aguardando o usuário.
