package br.hospital.consultas.adapter.out.persistence;

import br.hospital.consultas.application.port.out.EspecialidadeRepositorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.Especialidade;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class EspecialidadeJdbc implements EspecialidadeRepositorio {

    private final JdbcClient jdbc;

    EspecialidadeJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void inserir(Especialidade e) {
        try {
            jdbc.sql("insert into consultas.especialidade (id, nome) values (:id, :nome)")
                    .param("id", e.id()).param("nome", e.nome()).update();
        } catch (DuplicateKeyException ex) {
            throw new ConflitoException("já existe especialidade ativa com esse nome");
        }
    }

    @Override
    public List<Especialidade> listar() {
        return jdbc.sql("select id, nome from consultas.especialidade where ativo order by nome, id")
                .query(this::mapear).list();
    }

    @Override
    public boolean renomear(Especialidade e) {
        try {
            return jdbc.sql("update consultas.especialidade set nome = :nome where id = :id and ativo")
                    .param("id", e.id()).param("nome", e.nome()).update() > 0;
        } catch (DuplicateKeyException ex) {
            throw new ConflitoException("já existe especialidade ativa com esse nome");
        }
    }

    @Override
    public Optional<Especialidade> buscarParaExcluir(UUID id) {
        return jdbc.sql("select id, nome from consultas.especialidade where id = :id and ativo for update")
                .param("id", id).query(this::mapear).optional();
    }

    @Override
    public Optional<Especialidade> buscarParaVincular(UUID id) {
        return jdbc.sql("select id, nome from consultas.especialidade where id = :id and ativo for share")
                .param("id", id).query(this::mapear).optional();
    }

    @Override
    public void desativar(UUID id) {
        jdbc.sql("update consultas.especialidade set ativo = false where id = :id").param("id", id).update();
    }

    private Especialidade mapear(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Especialidade(rs.getObject("id", UUID.class), rs.getString("nome"));
    }
}
