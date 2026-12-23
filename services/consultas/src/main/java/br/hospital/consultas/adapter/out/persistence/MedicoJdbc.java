package br.hospital.consultas.adapter.out.persistence;

import br.hospital.consultas.application.port.out.MedicoRepositorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.Especialidade;
import br.hospital.consultas.domain.Medico;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class MedicoJdbc implements MedicoRepositorio {

    private static final String SELECT = """
            select m.id, m.nome, m.crm, m.keycloak_user_id, e.id as esp_id, e.nome as esp_nome
            from consultas.medico m join consultas.especialidade e on e.id = m.especialidade_id
            where m.ativo""";

    private final JdbcClient jdbc;

    MedicoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void inserir(Medico m) {
        try {
            jdbc.sql("""
                    insert into consultas.medico (id, nome, crm, especialidade_id, keycloak_user_id)
                    values (:id, :nome, :crm, :esp, :kc)""")
                    .param("id", m.id()).param("nome", m.nome()).param("crm", m.crm())
                    .param("esp", m.especialidade().id()).param("kc", m.keycloakUserId()).update();
        } catch (DuplicateKeyException ex) {
            throw new ConflitoException("já existe médico ativo com esse crm ou keycloakUserId");
        }
    }

    @Override
    public Optional<Medico> buscar(UUID id) {
        return jdbc.sql(SELECT + " and m.id = :id").param("id", id).query(this::mapear).optional();
    }

    @Override
    public List<Medico> listar(UUID especialidadeId) {
        if (especialidadeId == null) {
            return jdbc.sql(SELECT + " order by m.nome, m.id").query(this::mapear).list();
        }
        return jdbc.sql(SELECT + " and m.especialidade_id = :esp order by m.nome, m.id")
                .param("esp", especialidadeId).query(this::mapear).list();
    }

    @Override
    public boolean atualizar(Medico m) {
        return jdbc.sql("update consultas.medico set nome = :nome, especialidade_id = :esp where id = :id and ativo")
                .param("id", m.id()).param("nome", m.nome()).param("esp", m.especialidade().id()).update() > 0;
    }

    @Override
    public boolean desativar(UUID id) {
        return jdbc.sql("update consultas.medico set ativo = false where id = :id and ativo")
                .param("id", id).update() > 0;
    }

    @Override
    public Optional<Medico> buscarParaExcluir(UUID id) {
        return jdbc.sql(SELECT + " and m.id = :id for update of m").param("id", id).query(this::mapear).optional();
    }

    @Override
    public Optional<Boolean> ativoParaAgendar(UUID id) {
        return jdbc.sql("select ativo from consultas.medico where id = :id for share").param("id", id)
                .query(Boolean.class).optional();
    }

    @Override
    public Optional<UUID> idPorKeycloakUser(String sub) {
        return jdbc.sql("select id from consultas.medico where ativo and keycloak_user_id::text = :sub")
                .param("sub", sub).query(UUID.class).optional();
    }

    @Override
    public boolean existeAtivoNaEspecialidade(UUID especialidadeId) {
        return jdbc.sql("select exists (select 1 from consultas.medico where especialidade_id = :esp and ativo)")
                .param("esp", especialidadeId).query(Boolean.class).single();
    }

    private Medico mapear(ResultSet rs, int i) throws SQLException {
        return new Medico(rs.getObject("id", UUID.class), rs.getString("nome"), rs.getString("crm"),
                new Especialidade(rs.getObject("esp_id", UUID.class), rs.getString("esp_nome")),
                rs.getObject("keycloak_user_id", UUID.class));
    }
}
