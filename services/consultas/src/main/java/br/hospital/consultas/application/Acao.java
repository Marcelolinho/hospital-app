package br.hospital.consultas.application;

/** Ações auditadas, com os mesmos nomes gravados em auditoria.acao. */
public enum Acao {
    ESPECIALIDADE_CRIADA(RecursoTipo.ESPECIALIDADE), ESPECIALIDADE_EDITADA(RecursoTipo.ESPECIALIDADE),
    ESPECIALIDADE_EXCLUIDA(RecursoTipo.ESPECIALIDADE),
    MEDICO_CRIADO(RecursoTipo.MEDICO), MEDICO_EDITADO(RecursoTipo.MEDICO), MEDICO_EXCLUIDO(RecursoTipo.MEDICO),
    PACIENTE_CRIADO(RecursoTipo.PACIENTE), PACIENTE_EDITADO(RecursoTipo.PACIENTE), PACIENTE_EXCLUIDO(RecursoTipo.PACIENTE),
    CONSULTA_AGENDADA(RecursoTipo.CONSULTA), CONSULTA_REJEITADA(RecursoTipo.CONSULTA), CONSULTA_CANCELADA(RecursoTipo.CONSULTA);

    private final RecursoTipo recursoTipo;

    Acao(RecursoTipo recursoTipo) {
        this.recursoTipo = recursoTipo;
    }

    public RecursoTipo recursoTipo() {
        return recursoTipo;
    }
}
