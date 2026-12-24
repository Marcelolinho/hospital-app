# 006: Logs e auditoria no Cassandra, painéis no Grafana

## Objetivo
Guardar no Cassandra os logs dos quatro serviços e a auditoria do MS Consultas, e mostrar os dois no Grafana.

## Regras

### Nunca atrapalhar o serviço
- Cassandra parado, pendurado ou lento não muda resposta, latência percebida, health nem subida de nenhum serviço. Os serviços também sobem sem ele.
- A gravação sai de uma fila limitada em memória, com thread própria. Quem registra o log nunca espera. Fila cheia descarta o registro.
- Gravação que falha é tentada de novo, sem duplicar a linha. Registro na fila há mais de 2 min (logs) ou 24 h (auditoria) é descartado.
- O descarte é contado e avisado no console, sem uma linha por registro perdido.
- Quando o Cassandra volta, a gravação volta sozinha, sem reiniciar o serviço. O que foi descartado não é recuperado: logs e auditoria podem ter lacunas desse período. O que ainda estava na fila pode ser gravado depois.
- A auditoria tem fila própria: uma enxurrada de logs não descarta auditoria.
- No encerramento, o que está nas filas é gravado, com prazo de 3 s no total.
- O console continua recebendo todos os logs. O log do próprio driver do Cassandra vai só para o console, para não realimentar a fila.

### Logs de aplicação
- Os quatro serviços gravam do nível INFO para cima.
- Mensagem limitada a 8 KB e pilha de exceção a 16 KB; o excesso é cortado.
- Guardados por 30 dias.

### Auditoria
- Registra toda mudança de estado confirmada no MS Consultas, só depois do commit. Operação que falhou (4xx, 5xx, rollback) não é auditada. Leituras e acessos negados também não.
- PUT aceito com os mesmos dados também gera `*_EDITADO` ou `*_EDITADA`.
- Comando repetido e já processado não gera segundo registro.
- Guardada por 1 ano.

| Ação | `recurso_tipo` | Ator |
|---|---|---|
| `ESPECIALIDADE_CRIADA`, `ESPECIALIDADE_EDITADA`, `ESPECIALIDADE_EXCLUIDA` | `ESPECIALIDADE` | ADMIN |
| `MEDICO_CRIADO`, `MEDICO_EDITADO`, `MEDICO_EXCLUIDO` | `MEDICO` | ADMIN |
| `PACIENTE_CRIADO` | `PACIENTE` | PACIENTE |
| `PACIENTE_EDITADO`, `PACIENTE_EXCLUIDO` | `PACIENTE` | PACIENTE em `/me`, ADMIN em `/pacientes/{id}` |
| `CONSULTA_AGENDADA`, `CONSULTA_REJEITADA` | `CONSULTA` | PACIENTE que pediu |
| `CONSULTA_CANCELADA` | `CONSULTA` | PACIENTE ou ADMIN |

### Dados pessoais
- A auditoria só tem identificadores: `sub` e papel de quem agiu, id do recurso e o motivo da rejeição. Nunca nome, CPF, CRM ou telefone.
- O código dos serviços não registra dado pessoal em log, nem mensagem de exceção que possa trazê-lo. Isso vale também para o console.
- No Cassandra, a pilha de exceção leva classe e linhas de código, sem a mensagem da exceção, que pode trazer dado pessoal (por exemplo, o CPF num erro de unicidade do Postgres).

## Contrato

### Cassandra (keyspace `hospital`)
Criado por `infra/cassandra/schema.cql`, idempotente, aplicado por um container que roda uma vez e termina. Datas em UTC.

| Tabela | Partição | Ordem | Colunas | TTL |
|---|---|---|---|---|
| `logs_aplicacao` | `servico` text, `dia` date | `instante` timestamp desc, `id` timeuuid | `nivel`, `logger`, `thread`, `mensagem`, `excecao` (nulo sem exceção) | 30 dias |
| `auditoria` | `mes` text (`AAAA-MM`) | `instante` timestamp desc, `id` timeuuid | `ator_sub`, `ator_papel`, `acao`, `recurso_tipo`, `recurso_id` uuid, `motivo` (só em `CONSULTA_REJEITADA`) | 1 ano |

- `servico`: `gateway`, `consultas`, `lembretes` ou `relatorios`.
- `instante` é o momento do fato, não o da gravação: nos logs, o do evento de log; na auditoria, o relógio do MS Consultas ao processar a operação (não o `solicitadoEm` do comando).
- TTL como padrão da tabela, com `TimeWindowCompactionStrategy`.

### `libs/cassandra-log-appender`
- Appender do Logback, em Java puro, sem depender do Spring. Os quatro serviços usam o mesmo.
- A auditoria sai por ele também: no MS Consultas, a camada de aplicação publica o fato e um adaptador de saída o registra. Domínio e aplicação não conhecem Cassandra nem Logback.
- Configuração por env: `CASSANDRA_CONTACT_POINTS` (`host:porta`) e `CASSANDRA_DATACENTER`. Sem `CASSANDRA_CONTACT_POINTS`, o appender fica desligado e o serviço só usa o console.

### Compose
- Cassandra 5.0.9, um nó, heap de 512 MB, volume próprio, sem porta publicada. Nenhum serviço de negócio depende dele em `depends_on`.
- Grafana 13.4.1 em `127.0.0.1:3000`, senha por env (`GRAFANA_PASSWORD`, padrão `admin`), sem acesso anônimo. Plugin `hadesarchitect-cassandra-datasource` 3.3.0 instalado na imagem, não baixado na subida.

### Grafana
Fonte de dados e painéis provisionados por arquivo:
- **Logs dos serviços** (uid `logs`): filtro por serviço; instante, nível, logger, mensagem e exceção. Padrão: últimas 6 h.
- **Auditoria** (uid `auditoria`): instante, ação, recurso, id, papel e `sub` do ator, motivo. Padrão: últimas 24 h.

## Limites aceitos
- Os painéis leem as partições do início e do fim do intervalo: logs até 2 dias seguidos, auditoria até 2 meses seguidos. As consultas escolhem a partição com `${__from:date:YYYY-MM-DD}` e `${__to:date:YYYY-MM-DD}` (ou `YYYY-MM`), e o dashboard usa o fuso UTC.
- Cassandra sem autenticação, só na rede do compose. Quem alcança essa rede pode apagar a auditoria. Resolver antes da fatia 8.
- Queda do processo perde o que estava na fila.

## Testes
Fora da suíte e2e, que só vê a API pública.
- `e2e/smoke/006-logs.sh`: verificação de aceitação contra o compose, 1:1 com os cenários abaixo. Escrita pelo PO antes do código; o dev não a altera.
- Fila, descarte, corte, retomada e encerramento: testes da lib, com Testcontainers onde precisar do Cassandra.
- Auditoria por ação, rollback e comando repetido: testes do MS Consultas.
- A suíte e2e inteira passa com o Cassandra no ar e também com ele parado.

## Cenários
Cada cenário é uma verificação de `e2e/smoke/006-logs.sh`, identificada pela tag `@SMOKE-006-NN`. Um Esquema do Cenário é uma verificação com um caso por linha de Exemplos. A suíte e2e (JUnit) não os executa: eles leem o Cassandra, o Grafana e o Docker.

Convenções:
- O script usa só `docker compose -f infra/docker-compose.yml`, `cqlsh` dentro do container `cassandra`, `curl` e `jq`. Não toca em containers de outros projetos.
- Cada verificação cria os próprios usuários, nomes, CPF, CRM, telefone e ids pela API, e busca por esses valores. Nada assume tabela vazia ou total global. O ambiente nunca é resetado.
- "Registro de auditoria do recurso R com a ação A" é a linha de `auditoria` do mês do fato (UTC) com `recurso_id` R e `acao` A, vista com o instante do fato dentro da janela da execução. "Uma única linha" vale depois de um registro sentinela posterior ter chegado: o script cria uma especialidade ao final e espera a linha dela antes de concluir qualquer ausência ou contagem.
- Esperas têm limite (auditoria: 90 s; logs: 30 s; Cassandra no ar de novo: 180 s; gravação retomada: 120 s). Nenhuma espera fixa vale como prova de sucesso.
- "Sem atraso perceptível": cada resposta leva no máximo 1 s a mais que a mais lenta das 6 respostas medidas com o Cassandra no ar.
- O script sempre religa o Cassandra ao sair (`docker compose start` e `unpause`), mesmo em falha ou Ctrl-C.
- O script não verifica o que não é observável por fora: fila, descarte, corte de mensagem e encerramento (testes da lib), auditoria de rollback e de comando repetido (testes do MS Consultas).

```gherkin
# language: pt
Funcionalidade: Logs e auditoria no Cassandra, painéis no Grafana

  @SMOKE-006-01
  Esquema do Cenário: Cada serviço grava seus logs em logs_aplicacao
    Quando o script consulta logs_aplicacao do serviço <serviço>, nas partições de hoje e de ontem (UTC), com instante nas últimas 24 h
    Então há ao menos uma linha, com "nivel" INFO, WARN ou ERROR e "instante" preenchido
    E nenhuma linha de nenhum serviço, desde o início da execução, tem nível DEBUG ou TRACE

    Exemplos:
      | serviço    |
      | gateway    |
      | consultas  |
      | lembretes  |
      | relatorios |

  @SMOKE-006-02
  Esquema do Cenário: Auditoria de especialidade
    Dado o ADMIN autenticado
    Quando ele faz <operação> numa especialidade nova
    Então a API responde <status>
    E há exatamente 1 registro de auditoria do recurso (o id da especialidade) com a ação <ação>, "recurso_tipo" ESPECIALIDADE, "ator_papel" ADMIN, "ator_sub" igual ao sub do ADMIN e "motivo" nulo

    Exemplos:
      | operação                               | status | ação                  |
      | POST /especialidades                   | 201    | ESPECIALIDADE_CRIADA  |
      | PUT /especialidades/{id} (novo nome)   | 200    | ESPECIALIDADE_EDITADA |
      | DELETE /especialidades/{id}            | 204    | ESPECIALIDADE_EXCLUIDA |

  @SMOKE-006-03
  Esquema do Cenário: Auditoria de médico
    Dado o ADMIN autenticado e uma especialidade
    Quando ele faz <operação> num médico novo
    Então a API responde <status>
    E há exatamente 1 registro de auditoria do recurso (o id do médico) com a ação <ação>, "recurso_tipo" MEDICO, "ator_papel" ADMIN, "ator_sub" igual ao sub do ADMIN e "motivo" nulo

    Exemplos:
      | operação                            | status | ação            |
      | POST /medicos                       | 201    | MEDICO_CRIADO   |
      | PUT /medicos/{id} (novo nome)       | 200    | MEDICO_EDITADO  |
      | DELETE /medicos/{id}                | 204    | MEDICO_EXCLUIDO |

  @SMOKE-006-04
  Cenário: Auditoria da criação do paciente
    Dado um usuário PACIENTE novo
    Quando ele faz POST /pacientes/me com nome, CPF e telefone inéditos
    Então a API responde 201
    E há exatamente 1 registro de auditoria do recurso (o id do paciente) com a ação PACIENTE_CRIADO, "recurso_tipo" PACIENTE, "ator_papel" PACIENTE, "ator_sub" igual ao sub dele e "motivo" nulo

  @SMOKE-006-05
  Esquema do Cenário: Auditoria da edição do paciente, por quem editou
    Dado um paciente cadastrado
    Quando <ator> faz <operação>
    Então a API responde 200
    E há exatamente 1 registro de auditoria do recurso (o id do paciente) com a ação PACIENTE_EDITADO, "ator_papel" <papel> e "ator_sub" igual ao sub de <ator>

    Exemplos:
      | ator                  | operação                           | papel    |
      | o próprio paciente    | PUT /pacientes/me                  | PACIENTE |
      | o ADMIN               | PUT /pacientes/{id}                | ADMIN    |

  @SMOKE-006-06
  Esquema do Cenário: Auditoria da exclusão do paciente, por quem excluiu
    Dado um paciente cadastrado
    Quando <ator> faz <operação>
    Então a API responde 204
    E há exatamente 1 registro de auditoria do recurso (o id do paciente) com a ação PACIENTE_EXCLUIDO, "ator_papel" <papel> e "ator_sub" igual ao sub de <ator>

    Exemplos:
      | ator                  | operação                           | papel    |
      | o próprio paciente    | DELETE /pacientes/me               | PACIENTE |
      | o ADMIN               | DELETE /pacientes/{id}             | ADMIN    |

  @SMOKE-006-07
  Esquema do Cenário: Auditoria do resultado do agendamento
    Dado um paciente cadastrado e um médico novo
    Quando o paciente pede uma consulta <pedido> e ela é processada
    Então há exatamente 1 registro de auditoria do recurso (o id da consulta) com a ação <ação>, "recurso_tipo" CONSULTA, "ator_papel" PACIENTE, "ator_sub" igual ao sub do paciente e "motivo" <motivo>

    Exemplos:
      | pedido                                             | ação               | motivo                |
      | com o médico novo, daqui a 48h                     | CONSULTA_AGENDADA  | nulo                  |
      | com um médico que nunca existiu, daqui a 49h       | CONSULTA_REJEITADA | MEDICO_NAO_ENCONTRADO |

  @SMOKE-006-08
  Esquema do Cenário: Auditoria do cancelamento, por quem cancelou
    Dado uma consulta AGENDADA do paciente, daqui a 48h
    Quando <ator> faz POST /consultas/{id}/cancelar
    Então a API responde 200
    E há exatamente 1 registro de auditoria do recurso (o id da consulta) com a ação CONSULTA_CANCELADA, "ator_papel" <papel> e "ator_sub" igual ao sub de <ator>
    E o registro CONSULTA_AGENDADA da mesma consulta continua único

    Exemplos:
      | ator               | papel    |
      | o paciente         | PACIENTE |
      | o ADMIN            | ADMIN    |

  @SMOKE-006-09
  Esquema do Cenário: Operação recusada não gera auditoria
    Dado <situação>
    Quando <operação> e a API responde <status>
    Então, depois de o registro sentinela posterior aparecer, <ausência>

    Exemplos:
      | situação                                      | operação                                              | status | ausência                                                          |
      | um usuário PACIENTE novo                      | ele faz POST /pacientes/me com CPF "123"              | 400    | nenhum registro tem o sub dele como "ator_sub"                    |
      | um usuário MEDICO novo                        | ele faz POST /especialidades                          | 403    | nenhum registro tem o sub dele como "ator_sub"                    |
      | um usuário PACIENTE novo e um uuid inexistente | ele faz POST /consultas/{uuid}/cancelar              | 404    | nenhum registro tem o sub dele como "ator_sub"                    |
      | o ADMIN e um uuid inexistente                 | ele faz PUT /especialidades/{uuid}                    | 404    | nenhum registro tem esse uuid como "recurso_id"                   |
      | uma especialidade existente                   | o ADMIN faz POST /especialidades com o mesmo nome     | 409    | a especialidade só tem o registro ESPECIALIDADE_CRIADA, um só     |
      | um usuário PACIENTE novo e outro com o mesmo CPF | o segundo faz POST /pacientes/me                   | 409    | nenhum registro tem o sub do segundo como "ator_sub"              |
      | uma consulta AGENDADA do paciente, daqui a 3h | o paciente faz POST /consultas/{id}/cancelar          | 422    | a consulta só tem o registro CONSULTA_AGENDADA, um só             |

  @SMOKE-006-10
  Cenário: Nenhum dado pessoal vai para as duas tabelas
    Dado os nomes, CPF, telefones, CRM e nomes de médico usados nas verificações anteriores, incluindo um cadastro recusado por CPF repetido
    Quando o script lê todas as linhas de auditoria e de logs_aplicacao dos quatro serviços desde o início da execução
    Então há ao menos uma linha de log lida (sem logs, a ausência não prova nada)
    E nenhuma linha, em nenhuma coluna (incluindo "mensagem" e "excecao"), contém algum desses valores, nem o CPF e o telefone com máscara

  @SMOKE-006-11
  Cenário: Retenção padrão e compactação das duas tabelas
    Quando o script lê system_schema.tables do keyspace hospital
    Então logs_aplicacao tem default_time_to_live 2592000 (30 dias)
    E auditoria tem default_time_to_live 31536000 (1 ano)
    E as duas usam TimeWindowCompactionStrategy

  @SMOKE-006-12
  Esquema do Cenário: Cassandra fora do ar não atrapalha, e a gravação volta sozinha
    Dado a medição de 6 respostas da API com o Cassandra no ar, e o instante de início do container consultas
    Quando o Cassandra fica <estado> e o script usa a API por 30 s: GET /me, GET /especialidades, POST /especialidades e um agendamento processado
    Então todas as respostas têm o status normal (200, 200, 201 e a consulta AGENDADA)
    E nenhuma resposta passa de 1 s acima da mais lenta medida com o Cassandra no ar
    E gateway, consultas, relatorios e lembretes seguem "healthy"
    Quando o Cassandra volta e responde a consultas
    Então, a cada 5 s, o script faz POST /especialidades até que o registro de auditoria de uma delas apareça, em até 120 s
    E o container consultas não foi reiniciado (mesmo instante de início)

    Exemplos:
      | estado                            |
      | parado (docker compose stop)      |
      | pausado (docker pause)            |

  @SMOKE-006-13
  Cenário: Serviço que sobe com o Cassandra parado fica saudável e passa a gravar
    Dado o Cassandra parado
    Quando o container consultas é recriado (docker compose up -d --force-recreate --no-deps consultas)
    Então o consultas fica "healthy" em até 180 s, com a API respondendo
    Quando o Cassandra volta
    Então, a cada 5 s, o script faz POST /especialidades até que o registro de auditoria de uma delas apareça, em até 120 s

  @SMOKE-006-14
  Esquema do Cenário: O Grafana exige login
    Quando uma requisição sem credenciais chama GET <caminho> no Grafana
    Então a resposta é 401
    E a mesma requisição com o usuário admin e a senha GRAFANA_PASSWORD responde 200

    Exemplos:
      | caminho                  |
      | /api/dashboards/uid/logs |
      | /api/datasources         |

  @SMOKE-006-15
  Cenário: A fonte de dados do Cassandra está saudável
    Quando o script lista as fontes de dados do Grafana
    Então existe uma do tipo hadesarchitect-cassandra-datasource
    E GET /api/datasources/uid/{uid}/health responde 200 com status "OK"

  @SMOKE-006-16
  Esquema do Cenário: Os dashboards provisionados existem
    Quando o script chama GET /api/dashboards/uid/<uid>
    Então a resposta é 200, com o título "<título>" e ao menos um painel
    E o intervalo padrão é "<intervalo>"

    Exemplos:
      | uid       | título              | intervalo |
      | logs      | Logs dos serviços   | now-6h    |
      | auditoria | Auditoria           | now-24h   |

  @SMOKE-006-17
  Esquema do Cenário: As consultas dos próprios painéis devolvem a linha criada pelo teste
    Dado o dashboard <uid> e <linha>
    Quando o script executa cada consulta do painel por /api/ds/query, com as variáveis do dashboard preenchidas (serviço "consultas") e o intervalo padrão do dashboard
    Então cada resposta é 200, sem erro
    E <resultado>

    Exemplos:
      | uid       | linha                                                          | resultado                                                    |
      | logs      | as 20 linhas de log mais recentes do consultas, lidas do Cassandra | ao menos a "mensagem" de uma delas aparece no resultado       |
      | auditoria | o registro sentinela (ESPECIALIDADE_CRIADA) desta execução     | o id da especialidade sentinela aparece no resultado          |
```
