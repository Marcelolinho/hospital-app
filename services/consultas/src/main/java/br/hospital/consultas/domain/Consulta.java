package br.hospital.consultas.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** pacienteId é null quando o sub não tinha cadastro ativo; motivo só existe em REJEITADA. */
public record Consulta(UUID id, UUID medicoId, UUID pacienteId, String pacienteSub, Instant inicio,
                       StatusConsulta status, Motivo motivo, Instant criadaEm) {

    public static Consulta agendada(UUID id, UUID medicoId, UUID pacienteId, String pacienteSub, Instant inicio,
                                    Instant agora) {
        return new Consulta(id, medicoId, pacienteId, pacienteSub, inicio, StatusConsulta.AGENDADA, null, agora);
    }

    /** Antecedência mínima do paciente; o ADMIN não tem. Tempo decorrido, sem fuso. */
    private static final Duration ANTECEDENCIA_DO_PACIENTE = Duration.ofHours(24);

    /** Ordem da spec: status (409), depois já começou (422), depois antecedência do paciente (422). */
    public Consulta cancelar(boolean admin, Instant agora) {
        if (status != StatusConsulta.AGENDADA) {
            throw new ConflitoException("só consulta agendada pode ser cancelada");
        }
        if (!inicio.isAfter(agora)) {
            throw new RegraDeNegocioException("a consulta já começou");
        }
        if (!admin && Duration.between(agora, inicio).compareTo(ANTECEDENCIA_DO_PACIENTE) < 0) {
            throw new RegraDeNegocioException("o paciente cancela com 24h ou mais de antecedência");
        }
        return new Consulta(id, medicoId, pacienteId, pacienteSub, inicio, StatusConsulta.CANCELADA, null, criadaEm);
    }

    public Consulta rejeitada(Motivo porque) {
        return new Consulta(id, medicoId, pacienteId, pacienteSub, inicio, StatusConsulta.REJEITADA, porque, criadaEm);
    }
}
