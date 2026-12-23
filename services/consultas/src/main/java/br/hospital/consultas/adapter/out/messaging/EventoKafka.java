package br.hospital.consultas.adapter.out.messaging;

import br.hospital.consultas.adapter.in.messaging.Topicos;
import br.hospital.consultas.application.ConsultaProcessada;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publica em consultas.eventos depois do commit, fora da thread da requisição: com o Kafka fora do ar o send() bloqueia
 * por max.block.ms, e isso seguraria a conexão do banco e a resposta. Uma fila limitada e uma única thread mantêm a
 * ordem dos eventos (AGENDADA antes de CANCELADA). Fila cheia descarta o evento com log: a spec aceita a perda de
 * eventos enquanto não há outbox. No encerramento, o que está na fila é enviado, com prazo.
 */
@Component
class EventoKafka {

    private static final Logger log = LoggerFactory.getLogger(EventoKafka.class);
    private static final Duration PRAZO_NO_ENCERRAMENTO = Duration.ofSeconds(10);

    /** motivo null aparece no JSON, apesar do non_null global. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Evento(UUID id, String tipo, String motivo, String ocorridoEm) {
    }

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final ExecutorService fila;
    private final AtomicLong descartados = new AtomicLong();

    @Autowired
    EventoKafka(KafkaTemplate<String, String> kafka, JsonMapper json, @Value("${app.eventos.fila:1000}") int capacidade) {
        this.kafka = kafka;
        this.json = json;
        this.fila = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(capacidade),
                r -> {
                    var t = new Thread(r, "eventos-kafka");
                    t.setDaemon(true);
                    return t;
                });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void publicar(ConsultaProcessada p) {
        var c = p.consulta();
        try {
            var evento = new Evento(c.id(), c.status().name(), c.motivo() == null ? null : c.motivo().name(),
                    p.ocorridoEm().toString());
            String valor = json.writeValueAsString(evento);
            fila.execute(() -> enviar(c.id(), valor));
        } catch (RejectedExecutionException e) {
            long n = descartados.incrementAndGet();
            if (n == 1 || n % 100 == 0) { // não enche o disco com o Kafka fora por horas
                log.warn("Fila de eventos cheia: {} descartados até agora (último: consulta {})", n, c.id());
            }
        } catch (RuntimeException e) {
            log.warn("Evento da consulta {} não publicado: {}", c.id(), e.getClass().getSimpleName());
        }
    }

    private void enviar(UUID id, String valor) {
        try {
            kafka.send(Topicos.EVENTOS, id.toString(), valor).whenComplete((r, e) -> {
                if (e != null) {
                    log.warn("Evento da consulta {} não publicado: {}", id, e.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException e) {
            log.warn("Evento da consulta {} não publicado: {}", id, e.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void encerrar() throws InterruptedException {
        fila.shutdown();
        if (!fila.awaitTermination(PRAZO_NO_ENCERRAMENTO.toMillis(), TimeUnit.MILLISECONDS)) {
            log.warn("Encerrando com {} eventos não enviados", fila.shutdownNow().size());
        }
        kafka.flush();
    }
}
