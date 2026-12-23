package br.hospital.consultas.adapter.out.messaging;

import br.hospital.consultas.adapter.in.messaging.Topicos;
import br.hospital.consultas.application.ConsultaProcessada;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/** Publica em consultas.eventos depois do commit. Falhar aqui não desfaz a consulta nem reprocessa o comando. */
@Component
class EventoKafka {

    private static final Logger log = LoggerFactory.getLogger(EventoKafka.class);

    /** motivo null aparece no JSON, apesar do non_null global. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Evento(UUID id, String tipo, String motivo, String ocorridoEm) {
    }

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    EventoKafka(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void publicar(ConsultaProcessada p) {
        var c = p.consulta();
        try {
            var evento = new Evento(c.id(), c.status().name(), c.motivo() == null ? null : c.motivo().name(),
                    p.ocorridoEm().toString());
            kafka.send(Topicos.EVENTOS, c.id().toString(), json.writeValueAsString(evento))
                    .whenComplete((r, e) -> {
                        if (e != null) {
                            log.warn("Evento da consulta {} não publicado: {}", c.id(), e.getClass().getSimpleName());
                        }
                    });
        } catch (RuntimeException e) {
            log.warn("Evento da consulta {} não publicado: {}", c.id(), e.getClass().getSimpleName());
        }
    }
}
