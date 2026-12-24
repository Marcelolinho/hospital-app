package br.hospital.consultas.application;

import br.hospital.consultas.application.port.out.ConsultaRepositorio;
import br.hospital.consultas.application.port.out.PacienteRepositorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.Paciente;
import br.hospital.consultas.domain.Papel;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class PacienteService {

    private final PacienteRepositorio pacientes;
    private final ConsultaRepositorio consultas;
    private final Clock clock;
    private final Auditor auditor;

    PacienteService(PacienteRepositorio pacientes, ConsultaRepositorio consultas, Clock clock, Auditor auditor) {
        this.auditor = auditor;
        this.pacientes = pacientes;
        this.consultas = consultas;
        this.clock = clock;
    }

    public Paciente criar(String sub, String nome, String cpf, String telefone) {
        var p = new Paciente(UUID.randomUUID(), sub, nome, cpf, telefone);
        pacientes.inserir(p);
        auditor.registrar(new Ator(sub, Papel.PACIENTE), Acao.PACIENTE_CRIADO, p.id());
        return p;
    }

    @Transactional(readOnly = true)
    public Paciente buscar(UUID id) {
        return pacientes.buscar(id).orElseThrow(PacienteService::naoEncontrado);
    }

    @Transactional(readOnly = true)
    public Paciente buscarPorSub(String sub) {
        return pacientes.buscarPorSub(sub).orElseThrow(PacienteService::naoEncontrado);
    }

    public Paciente atualizar(UUID id, String nome, String telefone, Ator ator) {
        var p = buscar(id).atualizar(nome, telefone);
        if (!pacientes.atualizar(p)) {
            throw naoEncontrado();
        }
        auditor.registrar(ator, Acao.PACIENTE_EDITADO, id);
        return p;
    }

    public void excluir(UUID id, Ator ator) {
        // a trava na linha do paciente faz um agendamento simultâneo esperar, e ver o cadastro inativo
        pacientes.buscarParaExcluir(id).orElseThrow(PacienteService::naoEncontrado);
        if (consultas.existeAgendadaFuturaDoPaciente(id, clock.instant())) {
            throw new ConflitoException("paciente com consulta agendada futura");
        }
        pacientes.desativar(id);
        auditor.registrar(ator, Acao.PACIENTE_EXCLUIDO, id);
    }

    @Transactional(readOnly = true)
    public Pagina<Paciente> listar(int page, int size) {
        Pagina.validar(page, size);
        return pacientes.listar(page, size);
    }

    private static NaoEncontradoException naoEncontrado() {
        return new NaoEncontradoException("paciente não encontrado");
    }
}
