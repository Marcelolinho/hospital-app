package br.hospital.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.log.Fakes.Armazem;
import br.hospital.log.Fakes.ConexaoFalsa;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

class CassandraTest {

    @Test
    void semContactPointsOAppenderFicaDesligadoENaoConecta() {
        var conectou = new AtomicBoolean();
        var cassandra = new Cassandra(Map.of(), () -> {
            conectou.set(true);
            return null;
        });

        cassandra.logs().registrar(Fakes.log("x"));
        cassandra.auditoria().registrar(Fakes.auditoria("A"));
        cassandra.fechar(Duration.ofSeconds(1));

        assertTrue(!conectou.get());
        assertTrue(!cassandra.ligado());
    }

    @Test
    void criarNaoEsperaOCassandra_aConexaoAcontecesNaThreadDeFundo() {
        var chamadoPor = new java.util.concurrent.atomic.AtomicReference<Thread>();
        var cassandra = new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", "cassandra:9042"), () -> new Conexao() {
            @Override
            public Armazenamento obter() {
                chamadoPor.set(Thread.currentThread());
                try {
                    Thread.sleep(10_000); // Cassandra pendurado: conectar demora
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }

            @Override
            public void fechar(Duration prazo) {
            }
        });

        long inicio = System.nanoTime();
        cassandra.logs().registrar(Fakes.log("x"));
        cassandra.auditoria().registrar(Fakes.auditoria("A"));
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertTrue(ms < 500, "levou " + ms + " ms");
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> chamadoPor.get() != null);
        assertTrue(chamadoPor.get() != Thread.currentThread());
        assertTrue(cassandra.ligado());
        long inicioFechar = System.nanoTime();
        cassandra.fechar(Duration.ofMillis(300));
        long msFechar = Duration.ofNanos(System.nanoTime() - inicioFechar).toMillis();
        assertTrue(msFechar < 1500, "fechar com a conexão pendurada levou " + msFechar + " ms: o prazo vale para as duas filas juntas");
    }

    @Test
    void enxurradaDeLogsNaoDescartaAuditoria() {
        var armazem = new Armazem();
        armazem.comportamento = r -> new CompletableFuture<>(); // tudo preso: as filas só enchem
        var cassandra = new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", "x:9042", "FILA_LOGS", "20", "FILA_AUDITORIA", "20"),
                () -> new ConexaoFalsa(armazem));

        for (int i = 0; i < 10_000; i++) {
            cassandra.logs().registrar(Fakes.log("l" + i));
        }
        for (int i = 0; i < 15; i++) {
            cassandra.auditoria().registrar(Fakes.auditoria("A" + i));
        }

        assertTrue(cassandra.descartadosDeLogs() > 9000);
        assertEquals(0, cassandra.descartadosDeAuditoria());
        cassandra.fechar(Duration.ofMillis(300));
    }

    @Test
    void fecharEIdempotenteEFechaAConexao() {
        var conexao = new ConexaoFalsa(new Armazem());
        var cassandra = new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", "x:9042"), () -> conexao);
        cassandra.logs().registrar(Fakes.log("x"));

        cassandra.fechar(Duration.ofSeconds(1));
        cassandra.fechar(Duration.ofSeconds(1));

        assertTrue(conexao.fechada);
    }

    @Test
    void auditoriaSobreviveAlemDoLimiteDeIdadeDosLogs() {
        var armazem = new Armazem();
        armazem.comportamento = r -> CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException("fora"));
        var cassandra = new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", "x:9042", "IDADE_LOGS_MS", "1500", "IDADE_AUDITORIA_MS", "86400000"),
                () -> new ConexaoFalsa(armazem));
        cassandra.logs().registrar(Fakes.log("log antigo"));
        cassandra.auditoria().registrar(Fakes.auditoria("ANTIGA"));
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> cassandra.falhasDeLogs() >= 1 && cassandra.falhasDeAuditoria() >= 1);
        try {
            Thread.sleep(2500); // passou o limite dos logs, e o Cassandra segue fora
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        armazem.comportamento = r -> CompletableFuture.completedFuture(null); // volta
        cassandra.logs().registrar(Fakes.log("log novo"));

        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> armazem.gravados.size() >= 2);
        var gravados = armazem.gravados;
        assertTrue(gravados.stream().anyMatch(g -> g instanceof RegistroAuditoria a && a.acao().equals("ANTIGA")), "a auditoria antiga deveria ser gravada");
        assertTrue(gravados.stream().anyMatch(g -> g instanceof RegistroLog l && l.mensagem().equals("log novo")));
        assertTrue(gravados.stream().noneMatch(g -> g instanceof RegistroLog l && l.mensagem().equals("log antigo")), "o log velho deveria ter sido descartado");
        cassandra.fechar(Duration.ofMillis(300));
    }

    @Test
    void fecharEncerraAAuditoriaPrimeiroEAsDuasDentroDoMesmoLimite() {
        var armazem = new Armazem();
        armazem.comportamento = r -> new CompletableFuture<>(); // tudo pendurado
        var linhas = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var cassandra = new Cassandra(Map.of("CASSANDRA_CONTACT_POINTS", "x:9042"), () -> new ConexaoFalsa(armazem), linhas::add);
        for (int i = 0; i < 40; i++) {
            cassandra.logs().registrar(Fakes.log("l" + i));
            cassandra.auditoria().registrar(Fakes.auditoria("A" + i));
        }
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> armazem.emVoo.get() >= 2);

        long inicio = System.nanoTime();
        cassandra.fechar(Duration.ofMillis(800));
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertTrue(ms < 2000, "fechar levou " + ms + " ms, com prazo total de 800 ms");
        int auditoria = -1;
        int logs = -1;
        for (int i = 0; i < linhas.size(); i++) {
            if (linhas.get(i).contains("encerrando") && linhas.get(i).contains("auditoria")) {
                auditoria = i;
            }
            if (linhas.get(i).contains("encerrando") && linhas.get(i).contains("de logs")) {
                logs = i;
            }
        }
        assertTrue(auditoria >= 0 && logs >= 0 && auditoria < logs, "a auditoria deveria encerrar primeiro: " + linhas);
    }
}
