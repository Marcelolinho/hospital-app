package br.hospital.consultas.application.port.out;

import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.domain.Paciente;
import java.util.Optional;
import java.util.UUID;

public interface PacienteRepositorio {

    /** @throws br.hospital.consultas.domain.ConflitoException se o CPF ou o sub já são de paciente ativo */
    void inserir(Paciente p);

    Optional<Paciente> buscar(UUID id);

    Optional<Paciente> buscarPorSub(String sub);

    /** @return false se não há paciente ativo com o id */
    boolean atualizar(Paciente p);

    /** Trava a linha contra escrita até o fim da transação: quem vai excluir o paciente. */
    Optional<Paciente> buscarParaExcluir(UUID id);

    /** Trava a linha contra exclusão: quem vai agendar para o sub. */
    Optional<Paciente> buscarParaAgendar(String sub);

    boolean desativar(UUID id);

    /** Ordenados por nome, com o id como desempate. */
    Pagina<Paciente> listar(int page, int size);
}
