-- Uma linha por consulta que já teve tentativa de envio.
--   tentativa_em não nulo: tentativa em aberto (gravada antes do envio, ainda sem resultado). Achar uma no início do
--                          ciclo é queda no meio do envio e conta como resultado incerto.
--   enviado_em não nulo:   SMS enviado (201).
--   incertas:              resultados incertos (timeout de leitura, conexão perdida, queda). Com 2, a consulta é encerrada.
create table lembretes.lembrete (
    consulta_id uuid primary key,
    enviado_em  timestamptz,
    twilio_sid  text,
    incertas    int not null default 0,
    tentativa_em timestamptz
);
