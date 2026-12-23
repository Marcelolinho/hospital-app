create table consultas.especialidade (
    id    uuid primary key,
    nome  text not null,
    ativo boolean not null default true
);
create unique index especialidade_nome_ativo on consultas.especialidade (lower(nome)) where ativo;

create table consultas.medico (
    id               uuid primary key,
    nome             text not null,
    crm              text not null,
    especialidade_id uuid not null references consultas.especialidade (id),
    keycloak_user_id uuid not null,
    ativo            boolean not null default true
);
create unique index medico_crm_ativo on consultas.medico (crm) where ativo;
create unique index medico_keycloak_user_id_ativo on consultas.medico (keycloak_user_id) where ativo;
create index medico_especialidade on consultas.medico (especialidade_id) where ativo;

create table consultas.paciente (
    id       uuid primary key,
    sub      text not null,
    nome     text not null,
    cpf      text not null,
    telefone text not null,
    ativo    boolean not null default true
);
create unique index paciente_cpf_ativo on consultas.paciente (cpf) where ativo;
create unique index paciente_sub_ativo on consultas.paciente (sub) where ativo;
