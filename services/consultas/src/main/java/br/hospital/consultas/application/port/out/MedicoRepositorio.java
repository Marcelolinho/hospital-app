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

    /** Trava a linha contra escrita até o fim da transação: quem vai excluir o médico. */
    Optional<Medico> buscarParaExcluir(UUID id);

    /** Trava a linha contra exclusão. Devolve se o médico está ativo; vazio se nunca existiu. */
    Optional<Boolean> ativoParaAgendar(UUID id);

    /** Id do médico ativo cujo usuário no Keycloak é o sub. */
    Optional<UUID> idPorKeycloakUser(String sub);

    boolean existeAtivoNaEspecialidade(UUID especialidadeId);
}
