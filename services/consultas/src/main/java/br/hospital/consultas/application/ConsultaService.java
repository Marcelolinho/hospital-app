package br.hospital.consultas.application;

import br.hospital.consultas.application.port.out.ConsultaRepositorio;
import br.hospital.consultas.application.port.out.MedicoRepositorio;
import br.hospital.consultas.application.port.out.PacienteRepositorio;
import br.hospital.consultas.domain.Consulta;
import br.hospital.consultas.domain.Horario;
import br.hospital.consultas.domain.Motivo;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.Paciente;
import br.hospital.consultas.domain.Papel;
import br.hospital.consultas.domain.ValidacaoException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ConsultaService {

    private final ConsultaRepositorio consultas;
    private final MedicoRepositorio medicos;
    private final PacienteRepositorio pacientes;
    private final Clock clock;
    private final ApplicationEventPublisher eventos;
    private final Auditor auditor;

    ConsultaService(ConsultaRepositorio consultas, MedicoRepositorio medicos, PacienteRepositorio pacientes, Clock clock,
                    ApplicationEventPublisher eventos, Auditor auditor) {
        this.auditor = auditor;
        this.consultas = consultas;
        this.medicos = medicos;
        this.pacientes = pacientes;
        this.clock = clock;
        this.eventos = eventos;
    }

    /** Grava AGENDADA ou REJEITADA pelo primeiro motivo da spec. Comando com id já gravado é ignorado. */
    public void processar(ComandoAgendar c) {
        if (consultas.existe(c.id())) {
            return;
        }
        Instant agora = clock.instant();
        // as travas (paciente, depois médico) vêm antes de gravar: excluir um deles espera este commit
        var paciente = pacientes.buscarParaAgendar(c.pacienteSub());
        UUID pacienteId = paciente.map(Paciente::id).orElse(null);
        var consulta = new Consulta(c.id(), c.medicoId(), pacienteId, c.pacienteSub(), c.inicio(), null, null, agora);

        Motivo motivo = Horario.violacao(c.inicio(), agora);
        if (motivo == null && paciente.isEmpty()) {
            motivo = Motivo.PACIENTE_NAO_CADASTRADO;
        }
        if (motivo == null) {
            var ativo = medicos.ativoParaAgendar(c.medicoId());
            if (ativo.isEmpty()) {
                motivo = Motivo.MEDICO_NAO_ENCONTRADO;
            } else if (!ativo.get()) {
                motivo = Motivo.MEDICO_INATIVO;
            }
        }
        for (int tentativa = 0; motivo == null; tentativa++) {
            var agendada = Consulta.agendada(c.id(), c.medicoId(), pacienteId, c.pacienteSub(), c.inicio(), agora);
            if (consultas.inserir(agendada)) {
                eventos.publishEvent(new ConsultaProcessada(agendada, agora));
                auditor.registrar(pedinte(c), Acao.CONSULTA_AGENDADA, c.id());
                return;
            }
            if (consultas.existe(c.id())) {
                return; // o mesmo comando chegou duas vezes ao mesmo tempo
            }
            // o insert conflitou; confere quem de fato ocupa o horário. Se nenhum ocupa mais (a consulta que ocupava
            // foi cancelada entre o insert e esta checagem), o horário está livre: tenta de novo, com limite.
            if (consultas.medicoOcupado(c.medicoId(), c.inicio())) {
                motivo = Motivo.MEDICO_OCUPADO;
            } else if (consultas.pacienteOcupado(pacienteId, c.inicio())) {
                motivo = Motivo.PACIENTE_OCUPADO;
            } else if (tentativa >= 2) {
                throw new IllegalStateException("conflito de horário que não se confirma"); // vai para as tentativas do consumidor
            }
        }
        var rejeitada = consulta.rejeitada(motivo);
        if (consultas.inserir(rejeitada)) {
            eventos.publishEvent(new ConsultaProcessada(rejeitada, agora));
            auditor.registrar(pedinte(c), Acao.CONSULTA_REJEITADA, c.id(), motivo.name());
        }
    }

    /**
     * Cancela pelo estado gravado (a linha fica travada): de dois cancelamentos simultâneos, o segundo vê CANCELADA e
     * recebe 409. Fora do escopo do ator é 404, como na leitura. A chave do Redis e o evento saem depois do commit.
     */
    public Consulta cancelar(UUID id, Ator ator) {
        boolean admin = ator.papel() == Papel.ADMIN;
        var consulta = consultas.buscarParaCancelar(id).filter(c -> admin || ator.sub().equals(c.pacienteSub()))
                .orElseThrow(() -> new NaoEncontradoException("consulta não encontrada"));
        Instant agora = clock.instant();
        var cancelada = consulta.cancelar(admin, agora);
        consultas.gravarCancelada(cancelada);
        eventos.publishEvent(new ConsultaProcessada(cancelada, agora));
        auditor.registrar(ator, Acao.CONSULTA_CANCELADA, id);
        return cancelada;
    }

    /** O ator do agendamento é o paciente que pediu (o sub veio do token, no gateway). */
    private static Ator pedinte(ComandoAgendar c) {
        return new Ator(c.pacienteSub(), Papel.PACIENTE);
    }

    /** Consulta fora do escopo do ator é 404, igual a inexistente. A permissão vale mesmo para o que veio do cache. */
    @Transactional(readOnly = true)
    public Consulta buscar(UUID id, Ator ator) {
        return consultas.buscar(id).filter(c -> podeVer(c, ator))
                .orElseThrow(() -> new NaoEncontradoException("consulta não encontrada"));
    }

    @Transactional(readOnly = true)
    public Pagina<Consulta> listar(Ator ator, Instant de, Instant ate, int page, int size) {
        Pagina.validar(page, size);
        if (de != null && ate != null && !de.isBefore(ate)) {
            throw new ValidacaoException("de deve ser anterior a ate");
        }
        return consultas.listar(ator, de, ate, page, size);
    }

    private boolean podeVer(Consulta c, Ator ator) {
        return switch (ator.papel()) {
            case ADMIN -> true;
            case PACIENTE -> ator.sub().equals(c.pacienteSub());
            case MEDICO -> medicos.idPorKeycloakUser(ator.sub()).filter(c.medicoId()::equals).isPresent();
        };
    }
}
