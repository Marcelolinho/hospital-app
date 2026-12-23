package br.hospital.consultas.application;

import br.hospital.consultas.application.port.out.EspecialidadeRepositorio;
import br.hospital.consultas.application.port.out.MedicoRepositorio;
import br.hospital.consultas.domain.Especialidade;
import br.hospital.consultas.domain.Medico;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.ReferenciaInvalidaException;
import br.hospital.consultas.domain.ValidacaoException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class MedicoService {

    private final MedicoRepositorio medicos;
    private final EspecialidadeRepositorio especialidades;

    MedicoService(MedicoRepositorio medicos, EspecialidadeRepositorio especialidades) {
        this.medicos = medicos;
        this.especialidades = especialidades;
    }

    public Medico criar(String nome, String crm, UUID especialidadeId, UUID keycloakUserId) {
        Medico.validar(nome, crm, keycloakUserId);
        var m = new Medico(UUID.randomUUID(), nome, crm, vincular(especialidadeId), keycloakUserId);
        medicos.inserir(m);
        return m;
    }

    @Transactional(readOnly = true)
    public Medico buscar(UUID id) {
        return medicos.buscar(id).orElseThrow(MedicoService::naoEncontrado);
    }

    @Transactional(readOnly = true)
    public List<Medico> listar(UUID especialidadeId) {
        return medicos.listar(especialidadeId);
    }

    public Medico atualizar(UUID id, String nome, UUID especialidadeId) {
        var atual = medicos.buscar(id).orElseThrow(MedicoService::naoEncontrado);
        var m = atual.comNomeEEspecialidade(nome, vincular(especialidadeId));
        if (!medicos.atualizar(m)) {
            throw naoEncontrado();
        }
        return m;
    }

    public void excluir(UUID id) {
        if (!medicos.desativar(id)) {
            throw naoEncontrado();
        }
    }

    /** A trava na linha da especialidade impede que ela seja excluída entre a checagem e a gravação do médico. */
    private Especialidade vincular(UUID especialidadeId) {
        if (especialidadeId == null) {
            throw new ValidacaoException("especialidadeId é obrigatório");
        }
        return especialidades.buscarParaVincular(especialidadeId)
                .orElseThrow(() -> new ReferenciaInvalidaException("especialidade inexistente"));
    }

    private static NaoEncontradoException naoEncontrado() {
        return new NaoEncontradoException("médico não encontrado");
    }
}
