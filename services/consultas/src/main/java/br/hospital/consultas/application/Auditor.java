package br.hospital.consultas.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Publica o fato auditado na transação em curso. */
@Component
class Auditor {

    private final ApplicationEventPublisher eventos;
    private final Clock clock;

    Auditor(ApplicationEventPublisher eventos, Clock clock) {
        this.eventos = eventos;
        this.clock = clock;
    }

    void registrar(Ator ator, Acao acao, UUID recursoId) {
        registrar(ator, acao, recursoId, null);
    }

    void registrar(Ator ator, Acao acao, UUID recursoId, String motivo) {
        eventos.publishEvent(new FatoAuditado(ator, acao, recursoId, motivo, clock.instant()));
    }
}
