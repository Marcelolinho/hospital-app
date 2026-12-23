package br.hospital.relatorios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Postgres e Redis reais. O banco é montado como no compose: o init do infra cria os usuários antes de qualquer tabela
 * e as migrations do MS Consultas rodam depois.
 */
class RelatorioIntegracaoTest {

    static PostgreSQLContainer postgres;
    static GenericContainer<?> redis;
    static JdbcClient dono;
    static DriverManagerDataSource doRelatorios;
    static StringRedisTemplate template;

    UUID especialidade;

    @BeforeAll
    static void infra() throws Exception {
        postgres = new PostgreSQLContainer("postgres:17.12");
        postgres.start();
        redis = new GenericContainer<>("redis:8.6.10-alpine").withExposedPorts(6379);
        redis.start();
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        dono = JdbcClient.create(ds);
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(Path.of("../../infra/postgres/init/01-usuarios.sql")));
            s.execute("alter role relatorios password 'relatorios'");
            for (String m : new String[] {"V1__cadastros.sql", "V2__consulta.sql", "V3__consulta_inicio.sql"}) {
                s.execute(Files.readString(Path.of("../consultas/src/main/resources/db/migration/" + m)));
            }
        }
        // socketTimeout: banco pendurado devolve erro em vez de prender a requisição
        doRelatorios = new DriverManagerDataSource(postgres.getJdbcUrl() + "&socketTimeout=2&connectTimeout=2", "relatorios", "relatorios");
        template = novoTemplate(redis.getHost(), redis.getMappedPort(6379));
    }

    @AfterAll
    static void fim() {
        postgres.stop();
        redis.stop();
    }

    static StringRedisTemplate novoTemplate(String host, int porta) {
        var cliente = LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build();
        var f = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, porta), cliente);
        f.afterPropertiesSet();
        var t = new StringRedisTemplate(f);
        t.afterPropertiesSet();
        return t;
    }

    @BeforeEach
    void limpar() {
        for (String t : new String[] {"consultas.consulta", "consultas.medico", "consultas.especialidade"}) {
            dono.sql("delete from " + t).update();
        }
        template.delete(template.keys(RedisCache.PREFIXO + "*"));
        especialidade = especialidade("Cardiologia");
    }

    private RelatorioService servico(Duration ttl) {
        return servico(doRelatorios, template, ttl);
    }

    private RelatorioService servico(DriverManagerDataSource ds, StringRedisTemplate redisTemplate, Duration ttl) {
        return new RelatorioService(new RelatorioRepositorio(JdbcClient.create(ds)),
                new RedisCache(redisTemplate, JsonMapper.builder().build(), ttl));
    }

    private UUID especialidade(String nome) {
        UUID id = UUID.randomUUID();
        dono.sql("insert into consultas.especialidade (id, nome) values (:id, :nome)").param("id", id).param("nome", nome).update();
        return id;
    }

    private UUID medico(String nome) {
        UUID id = UUID.randomUUID();
        dono.sql("insert into consultas.medico (id, nome, crm, especialidade_id, keycloak_user_id) values (:id, :nome, :crm, :esp, :kc)")
                .param("id", id).param("nome", nome).param("crm", "%06d/SP".formatted((int) (Math.random() * 1_000_000)))
                .param("esp", especialidade).param("kc", UUID.randomUUID()).update();
        return id;
    }

    private void consulta(UUID medico, Instant inicio, String status) {
        dono.sql("""
                insert into consultas.consulta (id, medico_id, paciente_id, paciente_sub, inicio, status, criada_em)
                values (:id, :m, null, 'sub', :inicio, :status, now())""")
                .param("id", UUID.randomUUID()).param("m", medico)
                .param("inicio", inicio.atOffset(java.time.ZoneOffset.UTC)).param("status", status).update();
    }

    private static final Instant T = Instant.parse("2031-03-10T12:00:00Z");
    private static final Periodo DIA = new Periodo(T, T.plus(Duration.ofDays(1)));

    @Test
    void medicoExcluidoComConsultaPassadaApareceERejeitadaDeMedicoInexistenteContaPorStatus() {
        UUID excluido = medico("Dr Excluído");
        UUID ativo = medico("Dra Ativa");
        var passado = new Periodo(Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2020-01-02T00:00:00Z"));
        consulta(excluido, Instant.parse("2020-01-01T10:00:00Z"), "AGENDADA");
        consulta(excluido, Instant.parse("2020-01-01T11:00:00Z"), "AGENDADA");
        consulta(ativo, Instant.parse("2020-01-01T12:00:00Z"), "AGENDADA");
        consulta(ativo, Instant.parse("2020-01-01T13:00:00Z"), "CANCELADA");
        consulta(UUID.randomUUID(), Instant.parse("2020-01-01T14:00:00Z"), "REJEITADA"); // médico que nunca existiu
        dono.sql("update consultas.medico set ativo = false where id = :id").param("id", excluido).update();
        // especialidade atual, não a da época
        UUID nova = especialidade("Neurologia");
        dono.sql("update consultas.medico set especialidade_id = :e where id = :id").param("e", nova).param("id", ativo).update();

        var porStatus = servico(Duration.ofSeconds(60)).porStatus(passado);
        var porMedico = servico(Duration.ofSeconds(60)).porMedico(passado);

        assertEquals(Map.of("AGENDADA", 3L, "REJEITADA", 1L, "CANCELADA", 1L), porStatus.totais());
        assertEquals(List.of("Dr Excluído", "Dra Ativa"), porMedico.medicos().stream().map(i -> i.nome()).toList());
        assertEquals(List.of(2L, 1L), porMedico.medicos().stream().map(i -> i.total()).toList());
        assertEquals("Neurologia", porMedico.medicos().get(1).especialidade());
        assertEquals("Cardiologia", porMedico.medicos().get(0).especialidade());
    }

    @Test
    void periodoSemConsultasTrazOsTresStatusComZero() {
        var r = servico(Duration.ofSeconds(60));
        assertEquals(Map.of("AGENDADA", 0L, "REJEITADA", 0L, "CANCELADA", 0L), r.porStatus(DIA).totais());
        assertEquals(List.of(), r.porMedico(DIA).medicos());
    }

    @Test
    void deEInclusivoEAteEExclusivo() {
        UUID m = medico("Dr A");
        consulta(m, T.minusSeconds(1), "AGENDADA");   // fora (antes)
        consulta(m, T, "AGENDADA");                   // dentro: de inclusivo
        consulta(m, T.plusSeconds(3600), "AGENDADA"); // dentro
        consulta(m, DIA.ate(), "AGENDADA");           // fora: ate exclusivo

        assertEquals(2L, servico(Duration.ofSeconds(60)).porStatus(DIA).totais().get("AGENDADA"));
        assertEquals(2L, servico(Duration.ofSeconds(60)).porMedico(DIA).medicos().get(0).total());
    }

    @Test
    void ordenaPorTotalDecrescenteDepoisPorNome() {
        UUID carla = medico("Carla");
        UUID beto = medico("Beto");
        UUID zelia = medico("Zélia");
        consulta(carla, T.plusSeconds(60), "AGENDADA");
        consulta(beto, T.plusSeconds(120), "AGENDADA");
        consulta(zelia, T.plusSeconds(180), "AGENDADA");
        consulta(zelia, T.plusSeconds(240), "AGENDADA");

        var nomes = servico(Duration.ofSeconds(60)).porMedico(DIA).medicos().stream().map(i -> i.nome()).toList();

        assertEquals(List.of("Zélia", "Beto", "Carla"), nomes);
    }

    @Test
    void mesmoPeriodoComOffsetsDiferentesUsaAMesmaChaveEOCacheSoExpiraPorTtl() throws Exception {
        UUID m = medico("Dr A");
        consulta(m, T.plusSeconds(60), "AGENDADA");
        var servico = servico(Duration.ofSeconds(2));
        var a = Periodo.de("2031-03-10T09:00:00-03:00", "2031-03-11T09:00:00-03:00");
        var b = Periodo.de("2031-03-10T12:00:00Z", "2031-03-11T21:45:00+09:45");

        assertEquals(1L, servico.porStatus(a).totais().get("AGENDADA"));
        consulta(m, T.plusSeconds(120), "AGENDADA"); // depois do primeiro pedido
        assertEquals(1L, servico.porStatus(b).totais().get("AGENDADA"), "mesma chave: veio do cache");
        assertEquals(1, template.keys(RedisCache.PREFIXO + "*").size());

        Thread.sleep(2500); // o TTL venceu
        assertEquals(2L, servico.porStatus(a).totais().get("AGENDADA"));
    }

    @Test
    void redisPausadoOuForaDoArNaoDerrubaORelatorio() {
        UUID m = medico("Dr A");
        consulta(m, T.plusSeconds(60), "AGENDADA");
        var docker = redis.getDockerClient();
        docker.pauseContainerCmd(redis.getContainerId()).exec(); // pendurado: pior que recusado
        try {
            long inicio = System.nanoTime();
            var r = servico(Duration.ofSeconds(60)).porStatus(DIA);
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            assertEquals(1L, r.totais().get("AGENDADA"));
            assertTrue(ms < 3000, "levou " + ms + " ms");
        } finally {
            docker.unpauseContainerCmd(redis.getContainerId()).exec();
        }
        var morto = novoTemplate("127.0.0.1", 1);
        assertEquals(1L, servico(doRelatorios, morto, Duration.ofSeconds(60)).porStatus(DIA).totais().get("AGENDADA"));
    }

    @Test
    void bancoPendurado_falhaRapidoComoIndisponivelENaoGravaOErroNoCache() {
        var docker = postgres.getDockerClient();
        docker.pauseContainerCmd(postgres.getContainerId()).exec();
        try {
            long inicio = System.nanoTime();
            var e = assertThrows(RuntimeException.class, () -> servico(Duration.ofSeconds(60)).porStatus(DIA));
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            assertTrue(ApiExceptionHandler.bancoIndisponivel(e), e.toString());
            assertTrue(ms < 8000, "levou " + ms + " ms");
        } finally {
            docker.unpauseContainerCmd(postgres.getContainerId()).exec();
        }
        assertTrue(template.keys(RedisCache.PREFIXO + "*").isEmpty(), "erro não pode ir para o cache");
        assertEquals(0L, servico(Duration.ofSeconds(60)).porStatus(DIA).totais().get("AGENDADA")); // recuperou
    }

    @Test
    void consultaLentaEstouraOTimeoutDeConsultaEViraIndisponivel() {
        var template = new JdbcTemplate(doRelatorios);
        template.setQueryTimeout(1);

        var e = assertThrows(RuntimeException.class, () -> JdbcClient.create(template).sql("select pg_sleep(5)").query().singleRow());

        assertTrue(ApiExceptionHandler.bancoIndisponivel(e), e.toString());
    }

    @Test
    void usuarioDoServicoSoLeConsultas() throws Exception {
        medico("Dr A");
        try (Connection c = doRelatorios.getConnection(); Statement s = c.createStatement()) {
            assertTrue(s.executeQuery("select count(*) from consultas.consulta").next());
            assertTrue(s.executeQuery("select count(*) from consultas.medico").next());
            for (String sql : new String[] {
                    "update consultas.medico set nome = 'x'",
                    "delete from consultas.consulta",
                    "insert into consultas.especialidade (id, nome) values (gen_random_uuid(), 'x')",
                    "truncate consultas.consulta",
                    "create table consultas.intruso (id int)",
                    "create schema intruso",
                    "create table public.intruso (id int)"}) {
                var e = assertThrows(SQLException.class, () -> s.execute(sql), sql);
                assertEquals("42501", e.getSQLState(), sql); // permission denied
            }
        }
        dono.sql("create table consultas.migration_futura (id int)").update(); // como uma migration futura do MS Consultas
        try (Connection c = doRelatorios.getConnection(); Statement s = c.createStatement()) {
            assertTrue(s.executeQuery("select count(*) from consultas.migration_futura").next());
            assertEquals("42501", assertThrows(SQLException.class, () -> s.execute("insert into consultas.migration_futura values (1)")).getSQLState());
        }
        dono.sql("drop table consultas.migration_futura").update();
    }
}
