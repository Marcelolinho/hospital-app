package br.hospital.log;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Fila limitada em memória com uma thread própria que grava no armazenamento.
 *
 * <ul>
 *   <li>{@link #oferecer} nunca bloqueia nem lança: fila cheia descarta o registro (contado e avisado, no máximo um aviso por
 *       intervalo).</li>
 *   <li>Gravações em voo limitadas por um semáforo; cada uma tem de terminar por timeout do driver. Sem conexão, a
 *       thread espera e os registros ficam na fila (limitada).</li>
 *   <li>Gravação que falha volta ao fim da fila e é tentada de novo, com espera crescente (1 s a 8 s) entre as tentativas.
 *       O registro leva o próprio id, então regravar o que o Cassandra já aplicou não duplica. Passou da idade máxima na fila
 *       (Cassandra fora por muito tempo), é descartado: lacunas são aceitas.</li>
 * </ul>
 */
final class FilaGravadora<T> {

    private final String nome;
    /** Registro e o instante em que entrou na fila: o que passa da idade máxima é descartado em vez de gravado. */
    private record Item<T>(T registro, long entrouNanos) {
    }

    private final BlockingQueue<Item<T>> fila;
    private final long idadeMaximaNanos;
    private volatile long retomarEmNanos;
    private volatile long esperaMs;
    private final Semaphore emVoo;
    private final int maxEmVoo;
    private final Conexao conexao;
    private final BiFunction<Armazenamento, T, CompletionStage<?>> gravar;
    private final Consumer<String> console;
    private final long intervaloDeAvisoNanos;
    private final long timeoutDaGravacaoMs;
    private final Thread thread;

    private final AtomicLong descartados = new AtomicLong();
    private final AtomicLong falhas = new AtomicLong();
    private final AtomicLong gravados = new AtomicLong();
    private final AtomicLong ultimoAviso = new AtomicLong(System.nanoTime());
    private final AtomicLong avisadosAte = new AtomicLong();
    private final AtomicLong falhasAvisadasAte = new AtomicLong();
    private long ultimoResumo = System.nanoTime();
    private long resumoFalhas;
    private long resumoDescartados;
    private volatile boolean encerrando;
    private volatile long limiteNanos = Long.MAX_VALUE;
    private volatile boolean semArmazenamentoAvisado;

    FilaGravadora(String nome, int capacidade, int maxEmVoo, Conexao conexao,
                  BiFunction<Armazenamento, T, CompletionStage<?>> gravar, Consumer<String> console, Duration intervaloDeAviso,
                  Duration timeoutDaGravacao, Duration idadeMaxima) {
        this.timeoutDaGravacaoMs = timeoutDaGravacao.toMillis();
        this.idadeMaximaNanos = idadeMaxima.toNanos();
        this.nome = nome;
        this.fila = new ArrayBlockingQueue<>(capacidade);
        this.maxEmVoo = maxEmVoo;
        this.emVoo = new Semaphore(maxEmVoo);
        this.conexao = conexao;
        this.gravar = gravar;
        this.console = console;
        this.intervaloDeAvisoNanos = intervaloDeAviso.toNanos();
        // a primeira perda é avisada na hora; as seguintes, no máximo uma vez por intervalo
        this.ultimoAviso.set(System.nanoTime() - intervaloDeAvisoNanos - 1);
        this.thread = new Thread(this::executar, "cassandra-log-" + nome);
        this.thread.setDaemon(true);
        this.thread.start();
    }

    /** Nunca bloqueia nem lança. @return se o registro entrou na fila */
    boolean oferecer(T registro) {
        try {
            if (registro == null || encerrando) {
                return false;
            }
            if (fila.offer(new Item<>(registro, System.nanoTime()))) {
                return true;
            }
            descartados.incrementAndGet();
            avisarDescarte();
            return false;
        } catch (Throwable e) {
            return false;
        }
    }

    private void avisarDescarte() {
        long agora = System.nanoTime();
        long anterior = ultimoAviso.get();
        if (agora - anterior >= intervaloDeAvisoNanos && ultimoAviso.compareAndSet(anterior, agora)) {
            long total = descartados.get();
            long desde = total - avisadosAte.getAndSet(total);
            console.accept("[cassandra-log] fila de " + nome + " cheia: " + desde + " registros descartados desde o último aviso (" + total
                    + " no total). O Cassandra está lento ou fora do ar.");
        }
    }

    private void avisarFalhas() {
        long agora = System.nanoTime();
        long anterior = ultimoAviso.get();
        if (agora - anterior >= intervaloDeAvisoNanos && ultimoAviso.compareAndSet(anterior, agora)) {
            long total = falhas.get();
            long desde = total - falhasAvisadasAte.getAndSet(total);
            console.accept("[cassandra-log] " + desde + " gravações de " + nome + " falharam desde o último aviso (" + total + " no total).");
        }
    }

    /** Resumo a cada intervalo, só enquanto houver falha ou descarte: mostra a recuperação sem uma linha por registro. */
    private void resumir() {
        long agora = System.nanoTime();
        if (agora - ultimoResumo < intervaloDeAvisoNanos) {
            return;
        }
        ultimoResumo = agora;
        long f = falhas.get();
        long d = descartados.get();
        long g = gravados.get();
        if (f != resumoFalhas || d != resumoDescartados) {
            console.accept("[cassandra-log] " + nome + ": gravados=" + g + " falhas=" + f + " descartados=" + d + " fila=" + fila.size()
                    + " emVoo=" + (maxEmVoo - emVoo.availablePermits()));
        }
        resumoFalhas = f;
        resumoDescartados = d;
    }

    private void executar() {
        while (true) {
            resumir();
            try {
                if (encerrando && (fila.isEmpty() || System.nanoTime() - limiteNanos > 0)) {
                    return;
                }
                Armazenamento armazenamento = conexao.obter();
                if (armazenamento == null) {
                    if (!semArmazenamentoAvisado) {
                        semArmazenamentoAvisado = true;
                        console.accept("[cassandra-log] sem conexão com o Cassandra para " + nome + "; os registros ficam na fila (limitada).");
                    }
                    pausa(500);
                    continue;
                }
                if (semArmazenamentoAvisado) {
                    semArmazenamentoAvisado = false;
                    console.accept("[cassandra-log] gravação de " + nome + " retomada.");
                }
                long espera = retomarEmNanos - System.nanoTime();
                if (espera > 0 && !encerrando) { // depois de uma falha, uma tentativa de cada vez, com espera crescente
                    pausa(Math.min(100, espera / 1_000_000 + 1));
                    continue;
                }
                Item<T> item = fila.poll(100, TimeUnit.MILLISECONDS);
                if (item == null) {
                    continue;
                }
                if (System.nanoTime() - item.entrouNanos() > idadeMaximaNanos) { // velho demais: não atrasa os novos
                    descartados.incrementAndGet();
                    avisarDescarte();
                    continue;
                }
                // bloqueia só esta thread; cada gravação em voo termina por timeout do driver, liberando a vaga
                if (!emVoo.tryAcquire(Math.max(1, Math.min(5_000, restanteMs())), TimeUnit.MILLISECONDS)) {
                    descartados.incrementAndGet();
                    continue;
                }
                gravarUm(armazenamento, item);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                falhas.incrementAndGet(); // nunca deixa a thread morrer
                pausa(100);
            }
        }
    }

    private long restanteMs() {
        return encerrando ? Math.max(0, (limiteNanos - System.nanoTime()) / 1_000_000) : 5_000;
    }

    private void gravarUm(Armazenamento armazenamento, Item<T> item) {
        T registro = item.registro();
        try {
            // O driver tem timeout próprio, mas a vaga não pode depender dele: se um futuro nunca completar, as vagas vazam
            // e a thread para de gravar para sempre (foi o que aconteceu depois de uma queda longa sob carga).
            gravar.apply(armazenamento, registro).toCompletableFuture()
                    .orTimeout(timeoutDaGravacaoMs, TimeUnit.MILLISECONDS).whenComplete((r, e) -> {
                emVoo.release();
                if (e == null) {
                    gravados.incrementAndGet();
                    esperaMs = 0;
                } else {
                    falhou(item);
                }
            });
        } catch (Throwable e) {
            emVoo.release();
            falhou(item);
        }
    }

    /**
     * Falha de gravação (Cassandra caiu, o driver ainda religa, timeout): o registro volta ao fim da fila e as tentativas
     * esperam 1 s, 2 s, 4 s... até 8 s. Assim o que foi produzido logo depois da volta do Cassandra não se perde enquanto
     * o driver reconecta. Fila cheia ou registro velho demais são descartados (e contados).
     */
    private void falhou(Item<T> item) {
        falhas.incrementAndGet();
        avisarFalhas();
        esperaMs = Math.min(8_000, Math.max(1_000, esperaMs * 2));
        retomarEmNanos = System.nanoTime() + esperaMs * 1_000_000;
        if (encerrando || System.nanoTime() - item.entrouNanos() > idadeMaximaNanos || !fila.offer(item)) {
            descartados.incrementAndGet();
            avisarDescarte();
        }
    }

    private static void pausa(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Grava o que está na fila e espera as gravações em voo, até o limite. O resto é descartado, com aviso. */
    void encerrar(long limiteNanos) {
        this.limiteNanos = limiteNanos;
        encerrando = true;
        try {
            long ms = Math.max(0, (limiteNanos - System.nanoTime()) / 1_000_000);
            if (ms > 0) { // join(0) esperaria para sempre
                thread.join(ms);
            }
            if (thread.isAlive()) {
                thread.interrupt();
            }
            long restante = Math.max(0, (limiteNanos - System.nanoTime()) / 1_000_000);
            boolean tudoGravado = emVoo.tryAcquire(maxEmVoo, restante, TimeUnit.MILLISECONDS);
            int perdidos = fila.size() + (tudoGravado ? 0 : maxEmVoo - emVoo.availablePermits());
            if (perdidos > 0) {
                descartados.addAndGet(perdidos);
                console.accept("[cassandra-log] encerrando: " + perdidos + " registros de " + nome + " não couberam no prazo e foram descartados.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    long descartados() {
        return descartados.get();
    }

    long falhas() {
        return falhas.get();
    }

    long gravados() {
        return gravados.get();
    }

    int tamanho() {
        return fila.size();
    }
}
