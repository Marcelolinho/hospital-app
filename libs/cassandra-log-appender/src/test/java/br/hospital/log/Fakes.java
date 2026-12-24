package br.hospital.log;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/** Armazenamento e conexão falsos: o comportamento é do teste. */
final class Fakes {

    private Fakes() {
    }

    static final class Armazem implements Armazenamento {
        final List<Object> gravados = new CopyOnWriteArrayList<>();
        final AtomicInteger emVoo = new AtomicInteger();
        final AtomicInteger maxEmVoo = new AtomicInteger();
        /** o que fazer com cada gravação: completar já, nunca completar, falhar, lançar... */
        volatile Function<Object, CompletionStage<?>> comportamento = r -> CompletableFuture.completedFuture(null);

        private CompletionStage<?> gravar(Object r) {
            int n = emVoo.incrementAndGet();
            maxEmVoo.accumulateAndGet(n, Math::max);
            var f = comportamento.apply(r).toCompletableFuture();
            f.whenComplete((v, e) -> {
                emVoo.decrementAndGet();
                if (e == null) {
                    gravados.add(r);
                }
            });
            return f;
        }

        @Override
        public CompletionStage<?> gravar(RegistroLog r) {
            return gravar((Object) r);
        }

        @Override
        public CompletionStage<?> gravar(RegistroAuditoria r) {
            return gravar((Object) r);
        }
    }

    static final class ConexaoFalsa implements Conexao {
        volatile Armazenamento armazenamento;
        final AtomicInteger tentativas = new AtomicInteger();
        volatile boolean fechada;

        ConexaoFalsa(Armazenamento armazenamento) {
            this.armazenamento = armazenamento;
        }

        @Override
        public Armazenamento obter() {
            tentativas.incrementAndGet();
            return armazenamento;
        }

        @Override
        public void fechar(Duration prazo) {
            fechada = true;
        }
    }

    static RegistroLog log(String mensagem) {
        return new RegistroLog(java.time.Instant.now(), "teste", "INFO", "x.Y", "main", mensagem, null);
    }

    static RegistroAuditoria auditoria(String acao) {
        return new RegistroAuditoria(java.time.Instant.now(), "sub", "ADMIN", acao, "ESPECIALIDADE", java.util.UUID.randomUUID(), null);
    }
}
