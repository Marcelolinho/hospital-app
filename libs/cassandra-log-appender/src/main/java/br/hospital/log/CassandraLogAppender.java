package br.hospital.log;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * Appender do Logback que grava no Cassandra, de INFO para cima. {@code append} nunca bloqueia nem lança, e este
 * appender nunca abre conexão: isso é da thread de fundo. Sem {@code CASSANDRA_CONTACT_POINTS} não faz nada.
 *
 * <pre>{@code <appender name="CASSANDRA" class="br.hospital.log.CassandraLogAppender"><servico>consultas</servico></appender>}</pre>
 */
public class CassandraLogAppender extends AppenderBase<ILoggingEvent> {

    /** Prazo total, para logs e auditoria, de gravar o que está nas filas ao encerrar. */
    static final Duration PRAZO_NO_ENCERRAMENTO = Duration.ofSeconds(3);

    private final Supplier<LogSink> fabrica;
    private LogSink sink;
    private String servico = "desconhecido";

    public CassandraLogAppender() {
        this(() -> Cassandra.instancia().logs());
    }

    CassandraLogAppender(Supplier<LogSink> fabrica) {
        this.fabrica = fabrica;
    }

    public void setServico(String servico) {
        this.servico = servico;
    }

    @Override
    public void start() {
        sink = fabrica.get();
        super.start();
    }

    @Override
    public void stop() {
        super.stop();
        if (sink != null) {
            Cassandra.instancia().fechar(PRAZO_NO_ENCERRAMENTO);
        }
    }

    @Override
    protected void append(ILoggingEvent evento) {
        try {
            if (sink == null || evento.getLevel().toInt() < Level.INFO_INT || doDriver(evento.getLoggerName())) {
                return;
            }
            sink.registrar(new RegistroLog(evento.getInstant(), servico, evento.getLevel().toString(), evento.getLoggerName(),
                    evento.getThreadName(), Texto.cortar(evento.getFormattedMessage(), Texto.LIMITE_MENSAGEM),
                    Texto.excecao(evento.getThrowableProxy())));
        } catch (Throwable e) {
            // nunca atrapalha quem registra o log
        }
    }

    /** O driver, o Netty e esta lib só vão para o console: gravá-los realimentaria a fila. */
    private static boolean doDriver(String logger) {
        return logger != null && (logger.startsWith("com.datastax.") || logger.startsWith("io.netty.") || logger.startsWith("br.hospital.log."));
    }
}
