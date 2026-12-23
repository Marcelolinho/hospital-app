package br.hospital.consultas.application;

import br.hospital.consultas.application.port.out.PacienteRepositorio;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.Paciente;
import br.hospital.consultas.domain.ValidacaoException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class PacienteService {

    private final PacienteRepositorio pacientes;

    PacienteService(PacienteRepositorio pacientes) {
        this.pacientes = pacientes;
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
        if (!pacientes.desativar(id)) {
            throw naoEncontrado();
        }
    }

    @Transactional(readOnly = true)
    public Pagina<Paciente> listar(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ValidacaoException("page deve ser >= 0 e size de 1 a 100");
        }
        return pacientes.listar(page, size);
    }

    private static NaoEncontradoException naoEncontrado() {
        return new NaoEncontradoException("paciente não encontrado");
    }
}
