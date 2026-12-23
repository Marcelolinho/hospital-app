package br.hospital.consultas.adapter.out.persistence;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.application.port.out.ConsultaRepositorio;
import br.hospital.consultas.domain.Consulta;
import br.hospital.consultas.domain.Motivo;
import br.hospital.consultas.domain.StatusConsulta;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ConsultaJdbc implements ConsultaRepositorio {

    private static final String COLUNAS = "id, medico_id, paciente_id, paciente_sub, inicio, status, motivo, criada_em";

    private final JdbcClient jdbc;

    ConsultaJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existe(UUID id) {
        return jdbc.sql("select exists (select 1 from consultas.consulta where id = :id)").param("id", id)
                .query(Boolean.class).single();
    }

    /** on conflict do nothing: a violação de índice vira 0 linhas em vez de abortar a transação do Postgres. */
    @Override
    public boolean inserir(Consulta c) {
        return jdbc.sql("""
                insert into consultas.consulta (id, medico_id, paciente_id, paciente_sub, inicio, status, motivo, criada_em)
                values (:id, :medico, :paciente, :sub, :inicio, :status, :motivo, :criada)
                on conflict do nothing""")
                .param("id", c.id()).param("medico", c.medicoId()).param("paciente", c.pacienteId(), java.sql.Types.OTHER)
                .param("sub", c.pacienteSub()).param("inicio", utc(c.inicio())).param("status", c.status().name())
                .param("motivo", c.motivo() == null ? null : c.motivo().name(), java.sql.Types.VARCHAR)
                .param("criada", utc(c.criadaEm())).update() > 0;
    }

    @Override
    public boolean medicoOcupado(UUID medicoId, Instant inicio) {
        return jdbc.sql("""
                select exists (select 1 from consultas.consulta
                               where medico_id = :medico and inicio = :inicio and status = 'AGENDADA')""")
                .param("medico", medicoId).param("inicio", utc(inicio)).query(Boolean.class).single();
    }

    @Override
    public boolean pacienteOcupado(UUID pacienteId, Instant inicio) {
        return jdbc.sql("""
                select exists (select 1 from consultas.consulta
                               where paciente_id = :paciente and inicio = :inicio and status = 'AGENDADA')""")
                .param("paciente", pacienteId).param("inicio", utc(inicio)).query(Boolean.class).single();
    }

    @Override
    public Optional<Consulta> buscarParaCancelar(UUID id) {
        return jdbc.sql("select " + COLUNAS + " from consultas.consulta where id = :id for update").param("id", id)
                .query(this::mapear).optional();
    }

    @Override
    public void gravarCancelada(Consulta c) {
        jdbc.sql("update consultas.consulta set status = 'CANCELADA', motivo = null where id = :id")
                .param("id", c.id()).update();
    }

    @Override
    public Optional<Consulta> buscar(UUID id) {
        return jdbc.sql("select " + COLUNAS + " from consultas.consulta where id = :id").param("id", id)
                .query(this::mapear).optional();
    }

    @Override
    public Pagina<Consulta> listar(Ator ator, Instant de, Instant ate, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where true");
        switch (ator.papel()) {
            case PACIENTE -> {
                where.append(" and paciente_sub = :sub");
                params.put("sub", ator.sub());
            }
            case MEDICO -> {
                where.append(" and medico_id in (select id from consultas.medico where ativo and keycloak_user_id::text = :sub)");
                params.put("sub", ator.sub());
            }
            case ADMIN -> { }
        }
        if (de != null) {
            where.append(" and inicio >= :de");
            params.put("de", utc(de));
        }
        if (ate != null) {
            where.append(" and inicio < :ate");
            params.put("ate", utc(ate));
        }
        var content = jdbc.sql("select " + COLUNAS + " from consultas.consulta" + where
                        + " order by inicio, id limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size).query(this::mapear).list();
        long total = jdbc.sql("select count(*) from consultas.consulta" + where).params(params).query(Long.class).single();
        return new Pagina<>(content, page, size, total, (total + size - 1) / size);
    }

    @Override
    public boolean existeAgendadaFuturaDoMedico(UUID medicoId, Instant agora) {
        return jdbc.sql("""
                select exists (select 1 from consultas.consulta
                               where medico_id = :id and status = 'AGENDADA' and inicio > :agora)""")
                .param("id", medicoId).param("agora", utc(agora)).query(Boolean.class).single();
    }

    @Override
    public boolean existeAgendadaFuturaDoPaciente(UUID pacienteId, Instant agora) {
        return jdbc.sql("""
                select exists (select 1 from consultas.consulta
                               where paciente_id = :id and status = 'AGENDADA' and inicio > :agora)""")
                .param("id", pacienteId).param("agora", utc(agora)).query(Boolean.class).single();
    }

    private static OffsetDateTime utc(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }

    private Consulta mapear(ResultSet rs, int n) throws SQLException {
        String motivo = rs.getString("motivo");
        return new Consulta(rs.getObject("id", UUID.class), rs.getObject("medico_id", UUID.class),
                rs.getObject("paciente_id", UUID.class), rs.getString("paciente_sub"),
                rs.getObject("inicio", OffsetDateTime.class).toInstant(), StatusConsulta.valueOf(rs.getString("status")),
                motivo == null ? null : Motivo.valueOf(motivo), rs.getObject("criada_em", OffsetDateTime.class).toInstant());
    }
}
