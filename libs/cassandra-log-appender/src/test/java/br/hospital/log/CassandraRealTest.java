package br.hospital.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.datastax.oss.driver.api.core.CqlSession;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** Cassandra 5.0.9 real, com o schema.cql do compose. */
class CassandraRealTest {

    static GenericContainer<?> cassandra;
    static CqlSession leitura;

    @BeforeAll
    static void subir() throws Exception {
        cassandra = new GenericContainer<>("cassandra:5.0.9").withExposedPorts(9042)
                .withEnv("MAX_HEAP_SIZE", "512M").withEnv("HEAP_NEWSIZE", "128M")
                .waitingFor(Wait.forLogMessage(".*Starting listening for CQL clients.*\\n", 1)).withStartupTimeout(Duration.ofMinutes(4));
        cassandra.start();
        leitura = sessao();
        for (String comando : Files.readString(Path.of("../../infra/cassandra/schema.cql")).replaceAll("(?m)^--.*$", "").split(";")) {
            if (!comando.isBlank()) {
                leitura.execute(comando.trim());
            }
        }
    }

    @AfterAll
    static void parar() {
        if (leitura != null) {
            leitura.close();
        }
        cassandra.stop();
    }

    private static CqlSession sessao() {
        return CqlSession.builder().addContactPoint(new InetSocketAddress(cassandra.getHost(), cassandra.getMappedPort(9042)))
                .withLocalDatacenter("datacenter1").build();
    }

    private static Cassandra novo() {
        var ponto = cassandra.getHost() + ":" + cassandra.getMappedPort(9042);
        return new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", ponto), () -> new ConexaoCassandra(ponto, "datacenter1", s -> { }));
    }

    @Test
    void gravaLogEAuditoriaComOInstanteDoFatoNasParticoesEmUtc() {
        var cass = novo();
        var instante = Instant.parse("2031-12-31T23:30:00Z"); // quase virando o dia e o mês em UTC
        String servico = "servico-" + UUID.randomUUID();
        UUID recurso = UUID.randomUUID();
        cass.logs().registrar(new RegistroLog(instante, servico, "WARN", "br.X", "t1", "mensagem é ✓", "java.lang.Erro\n\tat a.B.m(B.java:1)\n"));
        cass.logs().registrar(new RegistroLog(instante, servico, "INFO", "br.X", "t1", "sem exceção", null));
        cass.auditoria().registrar(new RegistroAuditoria(instante, "sub-1", "ADMIN", "ESPECIALIDADE_CRIADA", "ESPECIALIDADE", recurso, null));
        cass.auditoria().registrar(new RegistroAuditoria(instante, "sub-2", "PACIENTE", "CONSULTA_REJEITADA", "CONSULTA", recurso, "MEDICO_NAO_ENCONTRADO"));

        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() -> leitura.execute(
                "SELECT * FROM hospital.logs_aplicacao WHERE servico = ? AND dia = ?", servico, LocalDate.of(2031, 12, 31)).all().size() == 2);
        var linhas = leitura.execute("SELECT * FROM hospital.logs_aplicacao WHERE servico = ? AND dia = ?", servico, LocalDate.of(2031, 12, 31)).all();
        var comExcecao = linhas.stream().filter(l -> l.getString("nivel").equals("WARN")).findFirst().orElseThrow();
        assertEquals("mensagem é ✓", comExcecao.getString("mensagem"));
        assertEquals(instante, comExcecao.getInstant("instante"));
        assertTrue(comExcecao.getString("excecao").startsWith("java.lang.Erro"));
        assertNull(linhas.stream().filter(l -> l.getString("nivel").equals("INFO")).findFirst().orElseThrow().getString("excecao"));
        assertEquals(0, leitura.execute("SELECT * FROM hospital.logs_aplicacao WHERE servico = ? AND dia = ?", servico, LocalDate.of(2032, 1, 1)).all().size());

        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() -> leitura.execute(
                "SELECT * FROM hospital.auditoria WHERE mes = '2031-12' AND instante = ? ALLOW FILTERING", instante).all().stream()
                .filter(l -> recurso.equals(l.getUuid("recurso_id"))).count() == 2);
        var aud = leitura.execute("SELECT * FROM hospital.auditoria WHERE mes = '2031-12' AND instante = ? ALLOW FILTERING", instante).all().stream()
                .filter(l -> recurso.equals(l.getUuid("recurso_id"))).toList();
        var rejeitada = aud.stream().filter(l -> l.getString("acao").equals("CONSULTA_REJEITADA")).findFirst().orElseThrow();
        assertEquals("MEDICO_NAO_ENCONTRADO", rejeitada.getString("motivo"));
        assertEquals("sub-2", rejeitada.getString("ator_sub"));
        assertNull(aud.stream().filter(l -> l.getString("acao").equals("ESPECIALIDADE_CRIADA")).findFirst().orElseThrow().getString("motivo"));
        cass.fechar(Duration.ofSeconds(3));
    }

    @Test
    void cassandraPausadoNaoBloqueiaELimitaAMemoriaEAGravacaoVoltaSozinha() {
        var cass = novo();
        String servico = "pausa-" + UUID.randomUUID();
        cass.logs().registrar(new RegistroLog(Instant.now(), servico, "INFO", "x", "t", "antes", null));
        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() -> contar(servico) == 1);

        var docker = cassandra.getDockerClient();
        docker.pauseContainerCmd(cassandra.getContainerId()).exec(); // conexão aberta, sem resposta
        try {
            long inicio = System.nanoTime();
            for (int i = 0; i < 30_000; i++) {
                cass.logs().registrar(new RegistroLog(Instant.now(), servico, "INFO", "x", "t", "durante " + i, null));
                cass.auditoria().registrar(Fakes.auditoria("DURANTE"));
            }
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            assertTrue(ms < 3000, "registrar durante a pausa levou " + ms + " ms");
            assertTrue(cass.descartadosDeLogs() > 0, "a fila deveria ter descartado");
            try {
                Thread.sleep(8000); // mais que o timeout de 2 s das gravações em voo
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } finally {
            docker.unpauseContainerCmd(cassandra.getContainerId()).exec();
        }

        // volta sozinha: um registro novo, depois da retomada, chega ao Cassandra
        Awaitility.await().atMost(Duration.ofSeconds(120)).pollInterval(Duration.ofSeconds(2)).until(() -> {
            cass.logs().registrar(new RegistroLog(Instant.now(), servico, "INFO", "x", "t", "depois", null));
            return leitura.execute("SELECT * FROM hospital.logs_aplicacao WHERE servico = ? AND dia = ?", servico,
                    LocalDate.now(ZoneOffset.UTC)).all().stream().anyMatch(l -> "depois".equals(l.getString("mensagem")));
        });
        cass.fechar(Duration.ofSeconds(3));
    }

    private static long contar(String servico) {
        return leitura.execute("SELECT * FROM hospital.logs_aplicacao WHERE servico = ? AND dia = ?", servico,
                LocalDate.now(ZoneOffset.UTC)).all().size();
    }

    @Test
    void servicoSobeSemCassandraEPassaAGravarQuandoElePodeSerAlcancado() {
        var ponto = cassandra.getHost() + ":" + cassandra.getMappedPort(9042);
        var tentativas = new java.util.concurrent.atomic.AtomicInteger();
        var cass = new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", ponto), () -> new ConexaoCassandra("127.0.0.1:1", "datacenter1", s -> tentativas.incrementAndGet()));
        String servico = "semcass-" + UUID.randomUUID();

        long inicio = System.nanoTime();
        cass.logs().registrar(new RegistroLog(Instant.now(), servico, "INFO", "x", "t", "na fila", null));
        assertTrue(Duration.ofNanos(System.nanoTime() - inicio).toMillis() < 500);
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> tentativas.get() >= 1);
        assertEquals(0, contar(servico));
        cass.fechar(Duration.ofSeconds(1));
    }

    @Test
    void gravarOMesmoRegistroDuasVezesDaUmaLinhaSoNasDuasTabelas() throws Exception {
        var ponto = cassandra.getHost() + ":" + cassandra.getMappedPort(9042);
        var conexao = new ConexaoCassandra(ponto, "datacenter1", s -> { });
        Armazenamento a = Awaitility.await().atMost(Duration.ofSeconds(60)).until(conexao::obter, x -> x != null);
        String servico = "dup-" + UUID.randomUUID();
        var instante = Instant.parse("2032-03-04T05:06:07Z");
        var log = new RegistroLog(instante, servico, "INFO", "x", "t", "mesmo fato", null);
        var recurso = UUID.randomUUID();
        var aud = new RegistroAuditoria(instante, "sub", "ADMIN", "ESPECIALIDADE_CRIADA", "ESPECIALIDADE", recurso, null);

        // a segunda tentativa vem de um timeout que, na verdade, tinha sido aplicado
        a.gravar(log).toCompletableFuture().get(10, java.util.concurrent.TimeUnit.SECONDS);
        a.gravar(log).toCompletableFuture().get(10, java.util.concurrent.TimeUnit.SECONDS);
        a.gravar(aud).toCompletableFuture().get(10, java.util.concurrent.TimeUnit.SECONDS);
        a.gravar(aud).toCompletableFuture().get(10, java.util.concurrent.TimeUnit.SECONDS);

        assertEquals(1, leitura.execute("SELECT * FROM hospital.logs_aplicacao WHERE servico = ? AND dia = ?", servico, LocalDate.of(2032, 3, 4)).all().size());
        assertEquals(1, leitura.execute("SELECT * FROM hospital.auditoria WHERE mes = '2032-03' AND instante = ? ALLOW FILTERING", instante).all().stream()
                .filter(l -> recurso.equals(l.getUuid("recurso_id"))).count());
        conexao.fechar(Duration.ofSeconds(3));
    }
}
