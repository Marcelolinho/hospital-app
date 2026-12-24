# 006: Logs e auditoria no Cassandra, painéis no Grafana

## Objetivo
Guardar no Cassandra os logs dos quatro serviços e a auditoria do MS Consultas, e mostrar os dois no Grafana.

## Regras

### Nunca atrapalhar o serviço
- Cassandra parado, pendurado ou lento não muda resposta, latência percebida, health nem subida de nenhum serviço. Os serviços também sobem sem ele.
- A gravação sai de uma fila limitada em memória, com thread própria. Quem registra o log nunca espera. Fila cheia descarta o registro.
- O descarte é contado e avisado no console, sem uma linha por registro perdido.
- Quando o Cassandra volta, a gravação volta sozinha, sem reiniciar o serviço. O que foi descartado não é recuperado: logs e auditoria podem ter lacunas desse período.
- A auditoria tem fila própria: uma enxurrada de logs não descarta auditoria.
- No encerramento, o que está nas filas é gravado, com prazo de 3 s no total.
- O console continua recebendo todos os logs. O log do próprio driver do Cassandra vai só para o console, para não realimentar a fila.

### Logs de aplicação
- Os quatro serviços gravam do nível INFO para cima.
- Mensagem limitada a 8 KB e pilha de exceção a 16 KB; o excesso é cortado.
- Guardados por 30 dias.

### Auditoria
- Registra toda mudança de estado confirmada no MS Consultas, só depois do commit. Operação que falhou (4xx, 5xx, rollback) não é auditada. Leituras e acessos negados também não.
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
- O código dos serviços não registra dado pessoal em log.
- No Cassandra, a pilha de exceção leva classe e linhas de código, sem a mensagem da exceção, que pode trazer dado pessoal (por exemplo, o CPF num erro de unicidade do Postgres).

## Contrato

### Cassandra (keyspace `hospital`)
Criado por `infra/cassandra/schema.cql`, idempotente, aplicado por um container que roda uma vez e termina. Datas em UTC.

| Tabela | Partição | Ordem | Colunas | TTL |
|---|---|---|---|---|
| `logs_aplicacao` | `servico` text, `dia` date | `instante` timestamp desc, `id` timeuuid | `nivel`, `logger`, `thread`, `mensagem`, `excecao` (nulo sem exceção) | 30 dias |
| `auditoria` | `mes` text (`AAAA-MM`) | `instante` timestamp desc, `id` timeuuid | `ator_sub`, `ator_papel`, `acao`, `recurso_tipo`, `recurso_id` uuid, `motivo` (só em `CONSULTA_REJEITADA`) | 1 ano |

- `servico`: `gateway`, `consultas`, `lembretes` ou `relatorios`.
- `instante` é o momento do fato, não o da gravação.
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
- Os painéis leem as partições do início e do fim do intervalo: logs até 2 dias seguidos, auditoria até 2 meses seguidos.
- Cassandra sem autenticação, só na rede do compose. Quem alcança essa rede pode apagar a auditoria. Resolver antes da fatia 8.
- Queda do processo perde o que estava na fila.

## Testes
Fora da suíte e2e, que só vê a API pública.
- `e2e/smoke/006-logs.sh`: verificação de aceitação contra o compose, 1:1 com os cenários abaixo. Escrita pelo PO antes do código; o dev não a altera.
- Fila, descarte, corte, retomada e encerramento: testes da lib, com Testcontainers onde precisar do Cassandra.
- Auditoria por ação, rollback e comando repetido: testes do MS Consultas.
- A suíte e2e inteira passa com o Cassandra no ar e também com ele parado.

## Cenários
