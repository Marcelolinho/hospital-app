-- Os relatórios (MS Relatórios) filtram só pelo período do início. Sem este índice, contar por status varria a
-- tabela inteira; com ele, os dois relatórios leem só o período, em index-only scan (status e medico_id vão junto).
create index consulta_inicio on consultas.consulta (inicio) include (status, medico_id);
