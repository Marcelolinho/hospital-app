package br.hospital.consultas.application.port.out;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.domain.Consulta;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ConsultaRepositorio {

    boolean existe(UUID id);

    /**
     * Grava a consulta. Devolve false, sem erro nem transação abortada, se o id já existe ou se uma AGENDADA já
     * ocupa o horário do médico ou do paciente (os índices únicos parciais decidem).
     */
    boolean inserir(Consulta c);

    boolean pacienteOcupado(UUID pacienteId, Instant inicio);

    /** Lê do banco, nunca do cache, e trava a linha até o fim da transação: quem vai cancelar decide sobre o estado gravado. */
    Optional<Consulta> buscarParaCancelar(UUID id);

    void gravarCancelada(Consulta c);

    boolean medicoOcupado(UUID medicoId, Instant inicio);

    Optional<Consulta> buscar(UUID id);

    /** O escopo do ator vai no SQL. de é inclusivo e ate exclusivo; ambos opcionais. */
    Pagina<Consulta> listar(Ator ator, Instant de, Instant ate, int page, int size);

    boolean existeAgendadaFuturaDoMedico(UUID medicoId, Instant agora);

    boolean existeAgendadaFuturaDoPaciente(UUID pacienteId, Instant agora);
}
