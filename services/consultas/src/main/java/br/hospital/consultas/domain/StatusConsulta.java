package br.hospital.consultas.domain;

/** SOLICITADA só existe na resposta 202 do gateway; nunca chega ao banco. */
public enum StatusConsulta {
    AGENDADA, REJEITADA, CANCELADA
}
