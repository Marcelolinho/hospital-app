-- medico_id não tem FK: uma REJEITADA pode citar médico que nunca existiu.
create table consultas.consulta (
    id          uuid primary key,
    medico_id   uuid not null,
    paciente_id uuid,
    paciente_sub text not null,
    inicio      timestamptz not null,
    status      text not null check (status in ('AGENDADA', 'REJEITADA', 'CANCELADA')),
    motivo      text,
    criada_em   timestamptz not null
);
create unique index consulta_medico_slot on consultas.consulta (medico_id, inicio) where status = 'AGENDADA';
create unique index consulta_paciente_slot on consultas.consulta (paciente_id, inicio) where status = 'AGENDADA';
create index consulta_medico_inicio on consultas.consulta (medico_id, inicio);
create index consulta_paciente_sub_inicio on consultas.consulta (paciente_sub, inicio);
