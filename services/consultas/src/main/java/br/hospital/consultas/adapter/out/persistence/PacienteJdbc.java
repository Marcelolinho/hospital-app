package br.hospital.consultas.adapter.out.persistence;

import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.application.port.out.PacienteRepositorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.Paciente;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PacienteJdbc implements PacienteRepositorio {

    private static final String SELECT = "select id, sub, nome, cpf, telefone from consultas.paciente where ativo";

    private final JdbcClient jdbc;

    PacienteJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void inserir(Paciente p) {
        try {
            jdbc.sql("insert into consultas.paciente (id, sub, nome, cpf, telefone) values (:id, :sub, :nome, :cpf, :tel)")
                    .param("id", p.id()).param("sub", p.sub()).param("nome", p.nome())
                    .param("cpf", p.cpf()).param("tel", p.telefone()).update();
        } catch (DuplicateKeyException ex) {
            // sem a mensagem original: ela traz o CPF
            throw new ConflitoException("já existe paciente ativo com esse cpf ou usuário");
        }
    }

    @Override
    public Optional<Paciente> buscar(UUID id) {
        return jdbc.sql(SELECT + " and id = :id").param("id", id).query(this::mapear).optional();
    }

    @Override
    public Optional<Paciente> buscarPorSub(String sub) {
        return jdbc.sql(SELECT + " and sub = :sub").param("sub", sub).query(this::mapear).optional();
    }

    @Override
    public boolean atualizar(Paciente p) {
        return jdbc.sql("update consultas.paciente set nome = :nome, telefone = :tel where id = :id and ativo")
                .param("id", p.id()).param("nome", p.nome()).param("tel", p.telefone()).update() > 0;
    }

    @Override
    public Optional<Paciente> buscarParaExcluir(UUID id) {
        return jdbc.sql(SELECT + " and id = :id for update").param("id", id).query(this::mapear).optional();
    }

    @Override
    public Optional<Paciente> buscarParaAgendar(String sub) {
        return jdbc.sql(SELECT + " and sub = :sub for share").param("sub", sub).query(this::mapear).optional();
    }

    @Override
    public boolean desativar(UUID id) {
        return jdbc.sql("update consultas.paciente set ativo = false where id = :id and ativo")
                .param("id", id).update() > 0;
    }

    @Override
    public Pagina<Paciente> listar(int page, int size) {
        var content = jdbc.sql(SELECT + " order by nome, id limit :size offset :offset")
                .param("size", size).param("offset", (long) page * size).query(this::mapear).list();
        long total = jdbc.sql("select count(*) from consultas.paciente where ativo").query(Long.class).single();
        return new Pagina<>(content, page, size, total, (total + size - 1) / size);
    }

    private Paciente mapear(ResultSet rs, int i) throws SQLException {
        return new Paciente(rs.getObject("id", UUID.class), rs.getString("sub"), rs.getString("nome"),
                rs.getString("cpf"), rs.getString("telefone"));
    }
}
