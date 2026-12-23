package br.hospital.consultas.application.port.out;

import br.hospital.consultas.domain.Medico;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MedicoRepositorio {

    /** @throws br.hospital.consultas.domain.ConflitoException se o CRM ou o keycloakUserId já são de médico ativo */
    void inserir(Medico m);

    Optional<Medico> buscar(UUID id);

    /** Ordenados por nome; especialidadeId null lista todos. */
    List<Medico> listar(UUID especialidadeId);

    /** @return false se não há médico ativo com o id */
    boolean atualizar(Medico m);

    boolean desativar(UUID id);

    boolean existeAtivoNaEspecialidade(UUID especialidadeId);
}
