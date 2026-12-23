package br.hospital.consultas.application.port.out;

import br.hospital.consultas.domain.Especialidade;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EspecialidadeRepositorio {

    /** @throws br.hospital.consultas.domain.ConflitoException se já há especialidade ativa com o nome */
    void inserir(Especialidade e);

    List<Especialidade> listar();

    /** @return false se não há especialidade ativa com o id */
    boolean renomear(Especialidade e);

    /** Trava a linha contra escrita até o fim da transação: quem vai excluí-la. */
    Optional<Especialidade> buscarParaExcluir(UUID id);

    /** Trava a linha contra exclusão até o fim da transação: quem vai vincular um médico a ela. */
    Optional<Especialidade> buscarParaVincular(UUID id);

    void desativar(UUID id);
}
