package br.hospital.log;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.config.DefaultDriverOption;
import com.datastax.oss.driver.api.core.config.DriverConfigLoader;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Conexão real com o Cassandra, aberta só na thread de fundo, com tentativas de espera crescente (1 s até 15 s). O driver
 * religa sozinho depois que a sessão existe. Timeouts curtos: Cassandra pausado não prende nada por mais de 2 s.
 */
final class ConexaoCassandra implements Conexao {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("yyyy-MM");

    private final String host;
    private final int porta;
    private final String datacenter;
    private final Consumer<String> console;

    private CqlSession sessao;
    private Armazenamento armazenamento;
    private long proximaTentativa;
    private int falhas;
    private boolean fechada;

    ConexaoCassandra(String contactPoint, String datacenter, Consumer<String> console) {
        String primeiro = contactPoint.split(",")[0].trim();
        int dois = primeiro.lastIndexOf(':');
        this.host = dois < 0 ? primeiro : primeiro.substring(0, dois);
        this.porta = dois < 0 ? 9042 : Integer.parseInt(primeiro.substring(dois + 1));
        this.datacenter = datacenter;
        this.console = console;
    }

    @Override
    public synchronized Armazenamento obter() {
        if (armazenamento != null || fechada || System.nanoTime() - proximaTentativa < 0) {
            return armazenamento;
        }
        CqlSession nova = null;
        try {
            nova = CqlSession.builder().addContactPoint(InetSocketAddress.createUnresolved(host, porta))
                    .withLocalDatacenter(datacenter).withConfigLoader(configuracao()).build();
            armazenamento = new CassandraArmazenamento(nova);
            sessao = nova;
            if (falhas > 0) {
                console.accept("[cassandra-log] conectado ao Cassandra depois de " + falhas + " tentativas.");
            }
            falhas = 0;
        } catch (Throwable e) {
            if (nova != null) {
                nova.close();
            }
            falhas++;
            proximaTentativa = System.nanoTime() + Duration.ofSeconds(Math.min(15, 1L << Math.min(falhas, 4))).toNanos();
            if (falhas == 1 || falhas % 20 == 0) { // não enche o console com uma linha por tentativa
                console.accept("[cassandra-log] sem conexão com o Cassandra (" + e.getClass().getSimpleName() + "); tentativa " + falhas
                        + ", a próxima em instantes.");
            }
        }
        return armazenamento;
    }

    private static DriverConfigLoader configuracao() {
        return DriverConfigLoader.programmaticBuilder()
                .withDuration(DefaultDriverOption.REQUEST_TIMEOUT, TIMEOUT)
                .withDuration(DefaultDriverOption.CONNECTION_CONNECT_TIMEOUT, TIMEOUT)
                .withDuration(DefaultDriverOption.CONNECTION_INIT_QUERY_TIMEOUT, TIMEOUT)
                .withDuration(DefaultDriverOption.CONTROL_CONNECTION_TIMEOUT, TIMEOUT)
                .withDuration(DefaultDriverOption.HEARTBEAT_INTERVAL, Duration.ofSeconds(5))
                .withDuration(DefaultDriverOption.HEARTBEAT_TIMEOUT, TIMEOUT)
                .withDuration(DefaultDriverOption.RECONNECTION_BASE_DELAY, Duration.ofSeconds(1))
                .withDuration(DefaultDriverOption.RECONNECTION_MAX_DELAY, Duration.ofSeconds(10))
                .withBoolean(DefaultDriverOption.METADATA_SCHEMA_ENABLED, false)
                .withBoolean(DefaultDriverOption.METADATA_TOKEN_MAP_ENABLED, false)
                .withString(DefaultDriverOption.REQUEST_CONSISTENCY, "ONE")
                .withInt(DefaultDriverOption.NETTY_IO_SIZE, 1)
                .withInt(DefaultDriverOption.NETTY_ADMIN_SIZE, 1)
                .build();
    }

    @Override
    public void fechar(Duration prazo) {
        CqlSession s;
        synchronized (this) {
            fechada = true;
            s = sessao;
            sessao = null;
            armazenamento = null;
        }
        if (s != null) {
            try {
                s.closeAsync().toCompletableFuture().get(Math.max(1, prazo.toMillis()), TimeUnit.MILLISECONDS);
            } catch (Throwable e) {
                // o prazo acabou: o processo vai terminar de qualquer jeito
            }
        }
    }

    private static final class CassandraArmazenamento implements Armazenamento {

        private final CqlSession sessao;
        private final PreparedStatement inserirLog;
        private final PreparedStatement inserirAuditoria;

        CassandraArmazenamento(CqlSession sessao) {
            this.sessao = sessao;
            this.inserirLog = sessao.prepare("INSERT INTO hospital.logs_aplicacao "
                    + "(servico, dia, instante, id, nivel, logger, thread, mensagem, excecao) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
            this.inserirAuditoria = sessao.prepare("INSERT INTO hospital.auditoria "
                    + "(mes, instante, id, ator_sub, ator_papel, acao, recurso_tipo, recurso_id, motivo) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
        }

        @Override
        public CompletionStage<?> gravar(RegistroLog r) {
            BoundStatement b = inserirLog.bind(r.servico(), LocalDate.ofInstant(r.instante(), ZoneOffset.UTC), r.instante(),
                    r.id(), r.nivel(), r.logger(), r.thread(), r.mensagem(), r.excecao());
            if (r.excecao() == null) {
                b = b.unset(8); // sem exceção: não grava lápide
            }
            return sessao.executeAsync(b.setTimeout(TIMEOUT));
        }

        @Override
        public CompletionStage<?> gravar(RegistroAuditoria r) {
            BoundStatement b = inserirAuditoria.bind(YearMonth.from(r.instante().atOffset(ZoneOffset.UTC)).format(MES), r.instante(),
                    r.id(), r.atorSub(), r.atorPapel(), r.acao(), r.recursoTipo(), r.recursoId(), r.motivo());
            if (r.motivo() == null) {
                b = b.unset(8);
            }
            return sessao.executeAsync(b.setTimeout(TIMEOUT));
        }
    }
}
