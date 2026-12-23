package br.hospital.consultas.application;

import br.hospital.consultas.application.port.out.EspecialidadeRepositorio;
import br.hospital.consultas.application.port.out.MedicoRepositorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.Especialidade;
import br.hospital.consultas.domain.NaoEncontradoException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class EspecialidadeService {

    private final EspecialidadeRepositorio especialidades;
    private final MedicoRepositorio medicos;

    EspecialidadeService(EspecialidadeRepositorio especialidades, MedicoRepositorio medicos) {
        this.especialidades = especialidades;
        this.medicos = medicos;
    }

    public Especialidade criar(String nome) {
        var e = new Especialidade(UUID.randomUUID(), nome);
        especialidades.inserir(e);
        return e;
    }

    @Transactional(readOnly = true)
    public List<Especialidade> listar() {
        return especialidades.listar();
    }

    public Especialidade renomear(UUID id, String nome) {
        var e = new Especialidade(id, nome);
        if (!especialidades.renomear(e)) {
            throw new NaoEncontradoException("especialidade não encontrada");
        }
        return e;
    }

    public void excluir(UUID id) {
        especialidades.buscarParaExcluir(id).orElseThrow(() -> new NaoEncontradoException("especialidade não encontrada"));
        if (medicos.existeAtivoNaEspecialidade(id)) {
            throw new ConflitoException("especialidade em uso por médico ativo");
        }
        especialidades.desativar(id);
    }
}
