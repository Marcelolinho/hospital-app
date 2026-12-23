# 004: Lembretes

## Objetivo
Enviar um SMS pelo Twilio antes de cada consulta agendada.

## Regras
- A cada ciclo, o MS Lembretes busca consultas AGENDADA com início entre agora e agora + antecedência, ainda sem lembrete.
- Para cada uma, grava a tentativa, envia o SMS e grava o resultado. Se não consegue gravar a tentativa, não envia.
- Consulta com lembrete enviado não recebe outro.
- Consulta marcada já dentro da janela recebe o SMS no ciclo seguinte.
- Falha certa, em que o SMS não saiu (conexão recusada, 4xx ou 5xx): tenta em todo ciclo, até o início da consulta.
- Resultado incerto, em que o SMS pode ter saído (timeout de leitura, conexão perdida depois do envio ou queda do serviço no meio): tenta só mais uma vez. Dois resultados incertos encerram a consulta, com log.
- A falha de um envio não impede os demais do ciclo.
- Usa o telefone atual do cadastro.
- Telefone e corpo do SMS não vão para o log.

## Limites aceitos
- Num resultado incerto, o paciente pode receber dois SMS, nunca mais que isso. Também pode não receber nenhum, se as duas tentativas incertas não saíram. É preferível a repetir o envio a cada ciclo: com o Twilio lento, foram 9 SMS em 90 s para uma só consulta.
- Um número inválido é tentado em todo ciclo até a consulta começar.
- Um 5xx conta como falha certa. Se o Twilio aceitar o SMS e mesmo assim responder 5xx, o paciente recebe outro a cada ciclo.
- Uma única réplica. Com mais de uma, o envio duplicaria; resolver antes da fatia 8.

## Contrato
Sem API pública, só health check.

| Variável | Padrão | No compose |
|---|---|---|
| `LEMBRETE_INTERVALO` | 60s | 5s |
| `LEMBRETE_ANTECEDENCIA` | 24h | 24h |
| `TWILIO_BASE_URL` | `https://api.twilio.com` | WireMock |
| `TWILIO_ACCOUNT_SID` | obrigatória | `AC00000000000000000000000000000000` |
| `TWILIO_AUTH_TOKEN` | obrigatória | `token-falso` |
| `TWILIO_FROM` | obrigatória | `+15005550006` |

Chamada ao Twilio: `POST /2010-04-01/Accounts/{sid}/Messages.json`, Basic auth, formulário com `To`, `From` e `Body`. Sucesso é 201.

Texto, no fuso America/Sao_Paulo:
```
Lembrete: consulta com Ana Souza (Cardiologia) em 10/03/2027 às 14:30.
```

### Tabela (schema `lembretes`)
`lembrete(consulta_id PK, enviado_em null, twilio_sid null, incertas, tentativa_em null)`

`tentativa_em` preenchido é tentativa em aberto. `incertas` conta os resultados incertos.

## Notas para o e2e
- O WireMock publica a API e a administração (`/__admin`) em `http://localhost:8089`. O stub padrão, de baixa prioridade, responde 201 com `{"sid": "SM..."}` a qualquer envio. Cada teste usa um telefone único para achar seus SMS.
- Consulta a mais de 24h: o teste espera alguns ciclos e confere que nada foi enviado.
- Consulta cancelada não é testável por e2e de forma confiável. O paciente só cancela fora da janela, e o ADMIN pode cancelar dentro dela, mas o SMS pode sair antes do cancelamento. Fica no teste do serviço.

## Testes no serviço
Consulta cancelada, limites da janela, falha isolada dentro do ciclo, resultado incerto e queda do serviço no meio do envio.

## Cenários
Cada cenário é um teste e2e; o identificador é a tag `@E2E-NNN-NN`. Um Esquema do Cenário é um teste parametrizado, com um caso por linha de Exemplos.

Convenções:
- Termos da [002](002-agendar.md): "médico novo", "paciente cadastrado", "horário livre", "daqui a Nh", "processada". Aqui o paciente tem um telefone E.164 inédito, que identifica seus SMS no WireMock.
- "Os SMS do paciente" são as requisições recebidas pelo WireMock em `POST /2010-04-01/Accounts/{sid}/Messages.json` cujo campo `To` é o telefone dele.
- "Esperar N ciclos" é esperar N x `LEMBRETE_INTERVALO` (5 s no compose) depois da consulta processada.
- Os cenários 05, 06 e 07 configuram no WireMock uma resposta para o telefone do paciente (stub por `To`). O teste remove o stub no fim, mesmo quando falha, para o serviço não continuar tentando depois dele.

```gherkin
# language: pt
Funcionalidade: Lembrete por SMS antes da consulta

  @E2E-004-01
  Cenário: Consulta dentro da janela de 24h recebe o SMS
    Dado um paciente cadastrado com o telefone T e o médico "Ana Souza <token>" da especialidade "Cardiologia <token>"
    Quando o paciente agenda uma consulta daqui a 3h e ela é processada
    Então em até 30 s o WireMock recebe exatamente 1 SMS de To = T
    E a requisição usa Basic auth com o SID e o token configurados no compose, e From igual ao TWILIO_FROM
    E o Body é "Lembrete: consulta com Ana Souza <token> (Cardiologia <token>) em <dd/MM/yyyy> às <HH:mm>."
    E data e hora do Body são as do início da consulta no fuso America/Sao_Paulo

  @E2E-004-02
  Cenário: A mesma consulta não recebe um segundo lembrete
    Dado um paciente cadastrado com o telefone T e uma consulta AGENDADA daqui a 3h
    E o SMS do lembrete já recebido pelo WireMock
    Quando passam 3 ciclos
    Então o WireMock continua com exatamente 1 SMS de To = T

  @E2E-004-03
  Cenário: Consulta fora da janela de 24h não recebe SMS
    Dado um paciente cadastrado com o telefone T
    Quando ele agenda uma consulta daqui a 48h e ela é processada
    E passam 3 ciclos
    Então o WireMock não recebeu nenhum SMS de To = T

  @E2E-004-04
  Cenário: Consulta REJEITADA não gera lembrete
    Dado um paciente cadastrado com o telefone T
    Quando ele pede uma consulta daqui a 3h com um médico que nunca existiu
    E a consulta, depois de processada, está "REJEITADA" com "motivo" "MEDICO_NAO_ENCONTRADO"
    E passam 3 ciclos
    Então o WireMock não recebeu nenhum SMS de To = T

  @E2E-004-05
  Esquema do Cenário: Falha do Twilio não grava o lembrete e o envio é tentado de novo
    Dado que o Twilio responde <falha> às 2 primeiras chamadas com To = T e 201 às seguintes
    E um paciente cadastrado com o telefone T
    Quando ele agenda uma consulta daqui a 3h e ela é processada
    Então em até 60 s o WireMock recebeu 3 chamadas de To = T (2 falhas e 1 sucesso)
    E depois de mais 3 ciclos continua com exatamente 3
    E ao final o teste remove o stub de To = T

    Exemplos:
      | falha |
      | 500   |
      | 400   |

  @E2E-004-06
  Cenário: A falha no envio de um paciente não impede o lembrete dos demais
    Dado que o Twilio responde 500 a toda chamada com To = T1
    E dois pacientes cadastrados, o primeiro com o telefone T1 e o segundo com T2
    E cada um com uma consulta AGENDADA daqui a 3h, com médicos novos
    Então em até 30 s o WireMock recebe exatamente 1 SMS de To = T2 com o Body da consulta dele
    E o WireMock continua recebendo tentativas de To = T1
    E ao final o teste remove o stub de To = T1, o que encerra as tentativas do serviço

  @E2E-004-07
  Cenário: Twilio lento que aceita o envio: o paciente recebe no máximo 2 SMS
    Dado que o Twilio responde 201 com atraso de 7 s a toda chamada com To = T, mais que o timeout de leitura do serviço (5 s)
    E um paciente cadastrado com o telefone T
    Quando ele agenda uma consulta daqui a 3h e ela é processada
    Então em até 30 s o WireMock recebeu ao menos 1 SMS de To = T
    E durante os 60 s seguintes o total de SMS de To = T nunca passa de 2
    E ao final o teste remove o stub de To = T
```
