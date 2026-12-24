-- Idempotente: pode rodar a qualquer momento. Datas em UTC.
-- Um nó só: replication_factor 1. Retenção pelo TTL padrão da tabela; TimeWindowCompactionStrategy descarta janelas inteiras.
CREATE KEYSPACE IF NOT EXISTS hospital
  WITH replication = {'class': 'SimpleStrategy', 'replication_factor': 1};

CREATE TABLE IF NOT EXISTS hospital.logs_aplicacao (
  servico  text,
  dia      date,
  instante timestamp,
  id       timeuuid,
  nivel    text,
  logger   text,
  thread   text,
  mensagem text,
  excecao  text,
  PRIMARY KEY ((servico, dia), instante, id)
) WITH CLUSTERING ORDER BY (instante DESC, id ASC)
  AND default_time_to_live = 2592000
  AND compaction = {'class': 'TimeWindowCompactionStrategy', 'compaction_window_unit': 'DAYS', 'compaction_window_size': 1};

CREATE TABLE IF NOT EXISTS hospital.auditoria (
  mes          text,
  instante     timestamp,
  id           timeuuid,
  ator_sub     text,
  ator_papel   text,
  acao         text,
  recurso_tipo text,
  recurso_id   uuid,
  motivo       text,
  PRIMARY KEY ((mes), instante, id)
) WITH CLUSTERING ORDER BY (instante DESC, id ASC)
  AND default_time_to_live = 31536000
  AND compaction = {'class': 'TimeWindowCompactionStrategy', 'compaction_window_unit': 'DAYS', 'compaction_window_size': 7};
