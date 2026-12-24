package br.hospital.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CassandraLogAppenderTest {

    final List<RegistroLog> recebidos = new CopyOnWriteArrayList<>();
    final LoggerContext contexto = new LoggerContext();
    CassandraLogAppender appender;

    @BeforeEach
    void preparar() {
        appender = new CassandraLogAppender(() -> recebidos::add);
        appender.setContext(contexto);
        appender.setServico("consultas");
        appender.start();
    }

    private LoggingEvent evento(String logger, Level nivel, String mensagem, Throwable erro) {
        var e = new LoggingEvent("fqcn", contexto.getLogger(logger), nivel, mensagem, erro, null);
        e.setThreadName("worker-1");
        return e;
    }

    @Test
    void gravaServicoNivelLoggerThreadEMensagem() {
        appender.doAppend(evento("br.hospital.X", Level.WARN, "olá", null));

        var r = recebidos.get(0);
        assertEquals("consultas", r.servico());
        assertEquals("WARN", r.nivel());
        assertEquals("br.hospital.X", r.logger());
        assertEquals("worker-1", r.thread());
        assertEquals("olá", r.mensagem());
        assertNull(r.excecao());
    }

    @Test
    void oInstanteEODoEventoENaoODaGravacao() {
        var e = evento("br.hospital.X", Level.INFO, "m", null);
        e.setInstant(Instant.parse("2020-01-02T03:04:05.678Z"));

        appender.doAppend(e);

        assertEquals(Instant.parse("2020-01-02T03:04:05.678Z"), recebidos.get(0).instante());
    }

    @Test
    void soDoInfoParaCima() {
        appender.doAppend(evento("br.hospital.X", Level.DEBUG, "d", null));
        appender.doAppend(evento("br.hospital.X", Level.TRACE, "t", null));
        appender.doAppend(evento("br.hospital.X", Level.INFO, "i", null));
        appender.doAppend(evento("br.hospital.X", Level.ERROR, "e", null));

        assertEquals(List.of("i", "e"), recebidos.stream().map(RegistroLog::mensagem).toList());
    }

    @Test
    void loggersDoDriverENettyNuncaVaoParaOCassandra() {
        appender.doAppend(evento("com.datastax.oss.driver.internal.core.pool.ChannelPool", Level.WARN, "x", null));
        appender.doAppend(evento("io.netty.channel.DefaultChannelPipeline", Level.WARN, "x", null));
        appender.doAppend(evento("br.hospital.log.FilaGravadora", Level.WARN, "x", null));

        assertTrue(recebidos.isEmpty());
    }

    @Test
    void mensagemLongaECortadaEm8KbSemQuebrarCaractere() {
        appender.doAppend(evento("br.hospital.X", Level.INFO, "é".repeat(20_000), null));

        String m = recebidos.get(0).mensagem();
        assertTrue(m.getBytes(StandardCharsets.UTF_8).length <= 8 * 1024);
        assertEquals(4096, m.length());
    }

    @Test
    void excecaoVaiComClasseELinhasSemMensagem() {
        appender.doAppend(evento("br.hospital.X", Level.ERROR, "falhou", new IllegalStateException("CPF 52998224725")));

        String ex = recebidos.get(0).excecao();
        assertTrue(ex.startsWith("java.lang.IllegalStateException\n\tat "), ex);
        assertTrue(!ex.contains("52998224725"));
    }

    @Test
    void appendNuncaLancaMesmoSeOSinkLancar() {
        var ruim = new CassandraLogAppender(() -> r -> {
            throw new IllegalStateException("sink quebrado");
        });
        ruim.setContext(contexto);
        ruim.start();

        ruim.doAppend(evento("br.hospital.X", Level.ERROR, "x", new RuntimeException("y")));
    }

    @Test
    void semCassandraConfiguradoNaoFazNada() {
        var desligado = new CassandraLogAppender(() -> null);
        desligado.setContext(contexto);
        desligado.start();

        desligado.doAppend(evento("br.hospital.X", Level.ERROR, "x", null));
    }
}
