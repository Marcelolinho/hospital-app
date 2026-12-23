package br.hospital.consultas.application;

import br.hospital.consultas.application.port.out.ConsultaRepositorio;
import br.hospital.consultas.application.port.out.PacienteRepositorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.Paciente;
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

    PacienteService(PacienteRepositorio pacientes, ConsultaRepositorio consultas, Clock clock) {
        this.pacientes = pacientes;
        this.consultas = consultas;
        this.clock = clock;
    }

    public Paciente criar(String sub, String nome, String cpf, String telefone) {
        var p = new Paciente(UUID.randomUUID(), sub, nome, cpf, telefone);
        pacientes.inserir(p);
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

    public Paciente atualizar(UUID id, String nome, String telefone) {
        var p = buscar(id).atualizar(nome, telefone);
        if (!pacientes.atualizar(p)) {
            throw naoEncontrado();
        }
        return p;
    }

    public void excluir(UUID id) {
        // a trava na linha do paciente faz um agendamento simultâneo esperar, e ver o cadastro inativo
        pacientes.buscarParaExcluir(id).orElseThrow(PacienteService::naoEncontrado);
        if (consultas.existeAgendadaFuturaDoPaciente(id, clock.instant())) {
            throw new ConflitoException("paciente com consulta agendada futura");
        }
        pacientes.desativar(id);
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
