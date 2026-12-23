package br.hospital.relatorios;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Só SELECT no schema consultas; a contagem e a ordenação são do banco. */
@Repository
class RelatorioRepositorio {

    record ItemMedico(UUID medicoId, String nome, String especialidade, long total) {
    }

    private final JdbcClient jdbc;

    RelatorioRepositorio(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Os três status sempre aparecem, com zero se não houver. Inclui REJEITADA que cita médico inexistente. */
    Map<String, Long> porStatus(Periodo p) {
        Map<String, Long> totais = new LinkedHashMap<>();
        totais.put("AGENDADA", 0L);
        totais.put("REJEITADA", 0L);
        totais.put("CANCELADA", 0L);
        jdbc.sql("select status, count(*) as total from consultas.consulta where inicio >= :de and inicio < :ate group by status")
                .param("de", utc(p.de())).param("ate", utc(p.ate()))
                .query((rs, n) -> Map.entry(rs.getString("status"), rs.getLong("total"))).list()
                .forEach(e -> totais.put(e.getKey(), e.getValue()));
        return totais;
    }

    /** Só AGENDADA. Médico e especialidade sem filtro de ativo: o excluído aparece, com a especialidade atual. */
    List<ItemMedico> porMedico(Periodo p) {
        return jdbc.sql("""
                select m.id, m.nome, e.nome as especialidade, count(*) as total
                from consultas.consulta c
                join consultas.medico m on m.id = c.medico_id
                join consultas.especialidade e on e.id = m.especialidade_id
                where c.status = 'AGENDADA' and c.inicio >= :de and c.inicio < :ate
                group by m.id, m.nome, e.nome
                order by total desc, m.nome, m.id""")
                .param("de", utc(p.de())).param("ate", utc(p.ate()))
                .query((rs, n) -> new ItemMedico(rs.getObject("id", UUID.class), rs.getString("nome"),
                        rs.getString("especialidade"), rs.getLong("total"))).list();
    }

    private static OffsetDateTime utc(java.time.Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }
}
