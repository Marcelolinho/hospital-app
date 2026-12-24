package br.hospital.log;

import java.time.Duration;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Ponto único, por JVM, de gravação no Cassandra: duas filas independentes (logs e auditoria, para uma enxurrada de
 * logs não descartar auditoria) sobre a mesma conexão. Configuração por env:
 * {@code CASSANDRA_CONTACT_POINTS} ({@code host:porta}; sem ele fica desligado) e {@code CASSANDRA_DATACENTER}.
 */
public final class Cassandra {

    private static final int FILA_LOGS = 10_000;
    private static final int FILA_AUDITORIA = 2_000;
    private static final int EM_VOO = 32;
    /** O que espera na fila mais que isto (Cassandra fora do ar) é descartado: log velho não atrasa os novos. */
    private static final Duration IDADE_LOGS = Duration.ofMinutes(2);
    /** A auditoria aguenta mais: o limite de 2.000 registros da fila é que a protege de crescer sem fim. */
    private static final Duration IDADE_AUDITORIA = Duration.ofHours(24);
    private static final Duration AVISO = Duration.ofSeconds(10);
    /** Limite próprio de cada gravação em voo, um pouco acima do timeout de 2 s do driver. */
    private static final Duration TIMEOUT_DA_GRAVACAO = Duration.ofSeconds(3);
    private static final LogSink LOGS_DESLIGADO = r -> { };
    private static final AuditoriaSink AUDITORIA_DESLIGADA = r -> { };

    private static volatile Cassandra instancia;

    private final boolean ligado;
    private final Map<String, String> env;
    private final Supplier<Conexao> fabricaDeConexao;
    private final Consumer<String> console;
    private Conexao conexao;
    private FilaGravadora<RegistroLog> logs;
    private FilaGravadora<RegistroAuditoria> auditoria;
    private boolean fechado;

    /** Para testes: a conexão vem da fábrica, e FILA_LOGS / FILA_AUDITORIA do env mudam os limites. */
    Cassandra(Map<String, String> env, Supplier<Conexao> fabricaDeConexao) {
        this(env, fabricaDeConexao, Cassandra::console);
    }

    Cassandra(Map<String, String> env, Supplier<Conexao> fabricaDeConexao, Consumer<String> console) {
        this.console = console;
        this.env = env;
        this.ligado = env.get("CASSANDRA_CONTACT_POINTS") != null && !env.get("CASSANDRA_CONTACT_POINTS").isBlank();
        this.fabricaDeConexao = fabricaDeConexao;
    }

    /** A instância do processo, configurada pelo env. Não conecta: a conexão nasce na thread de fundo. */
    public static Cassandra instancia() {
        Cassandra c = instancia;
        if (c == null) {
            synchronized (Cassandra.class) {
                c = instancia;
                if (c == null) {
                    var env = System.getenv();
                    c = new Cassandra(env, () -> new ConexaoCassandra(env.get("CASSANDRA_CONTACT_POINTS"),
                            env.getOrDefault("CASSANDRA_DATACENTER", "datacenter1"), Cassandra::console));
                    instancia = c;
                }
            }
        }
        return c;
    }

    static void console(String linha) {
        System.err.println(linha); // nunca pelo Logback: realimentaria a fila
    }

    public boolean ligado() {
        return ligado && (logs != null || auditoria != null);
    }

    /** @return o destino dos logs; um destino que não faz nada se o Cassandra não está configurado */
    public synchronized LogSink logs() {
        if (!ligado || fechado) {
            return LOGS_DESLIGADO;
        }
        if (logs == null) {
            logs = new FilaGravadora<>("logs", numero("FILA_LOGS", FILA_LOGS), EM_VOO, conexao(), (a, r) -> a.gravar(r),
                    console, AVISO, TIMEOUT_DA_GRAVACAO, idade("IDADE_LOGS_MS", IDADE_LOGS));
        }
        var fila = logs;
        return fila::oferecer;
    }

    /** @return o destino da auditoria, com fila própria; não faz nada se o Cassandra não está configurado */
    public synchronized AuditoriaSink auditoria() {
        if (!ligado || fechado) {
            return AUDITORIA_DESLIGADA;
        }
        if (auditoria == null) {
            auditoria = new FilaGravadora<>("auditoria", numero("FILA_AUDITORIA", FILA_AUDITORIA), EM_VOO, conexao(),
                    (a, r) -> a.gravar(r), console, AVISO, TIMEOUT_DA_GRAVACAO, idade("IDADE_AUDITORIA_MS", IDADE_AUDITORIA));
        }
        var fila = auditoria;
        return fila::oferecer;
    }

    private Conexao conexao() {
        if (conexao == null) {
            conexao = fabricaDeConexao.get();
        }
        return conexao;
    }

    private int numero(String chave, int padrao) {
        try {
            return Integer.parseInt(env.getOrDefault(chave, ""));
        } catch (NumberFormatException e) {
            return padrao;
        }
    }

    private Duration idade(String chave, Duration padrao) {
        try {
            return Duration.ofMillis(Long.parseLong(env.getOrDefault(chave, "")));
        } catch (NumberFormatException e) {
            return padrao;
        }
    }

    long falhasDeLogs() {
        return logs == null ? 0 : logs.falhas();
    }

    long falhasDeAuditoria() {
        return auditoria == null ? 0 : auditoria.falhas();
    }

    long descartadosDeLogs() {
        return logs == null ? 0 : logs.descartados();
    }

    long descartadosDeAuditoria() {
        return auditoria == null ? 0 : auditoria.descartados();
    }

    /** Grava o que está nas filas e fecha a conexão, tudo dentro do prazo. Idempotente. */
    public void fechar(Duration prazo) {
        FilaGravadora<RegistroLog> l;
        FilaGravadora<RegistroAuditoria> a;
        Conexao c;
        synchronized (this) {
            if (fechado) {
                return;
            }
            fechado = true;
            l = logs;
            a = auditoria;
            c = conexao;
        }
        long limite = System.nanoTime() + prazo.toNanos();
        // a auditoria primeiro: se a fila de logs consumisse o prazo inteiro, a auditoria ficaria sem tempo
        if (a != null) {
            a.encerrar(limite);
        }
        if (l != null) {
            l.encerrar(limite);
        }
        if (c != null) {
            c.fechar(Duration.ofNanos(Math.max(0, limite - System.nanoTime())));
        }
    }
}
