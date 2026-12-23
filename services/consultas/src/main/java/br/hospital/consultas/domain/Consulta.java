package br.hospital.consultas.domain;

import java.time.Instant;
import java.util.UUID;

/** pacienteId é null quando o sub não tinha cadastro ativo; motivo só existe em REJEITADA. */
public record Consulta(UUID id, UUID medicoId, UUID pacienteId, String pacienteSub, Instant inicio,
                       StatusConsulta status, Motivo motivo, Instant criadaEm) {

    public static Consulta agendada(UUID id, UUID medicoId, UUID pacienteId, String pacienteSub, Instant inicio,
                                    Instant agora) {
        return new Consulta(id, medicoId, pacienteId, pacienteSub, inicio, StatusConsulta.AGENDADA, null, agora);
    }

    public Consulta rejeitada(Motivo porque) {
        return new Consulta(id, medicoId, pacienteId, pacienteSub, inicio, StatusConsulta.REJEITADA, porque, criadaEm);
    }
}
