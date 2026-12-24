package br.hospital.consultas.adapter.out.audit;

import br.hospital.consultas.application.FatoAuditado;
import br.hospital.log.AuditoriaSink;
import br.hospital.log.RegistroAuditoria;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Registra a auditoria no Cassandra depois do commit: um rollback não deixa rastro. O registro entra numa fila própria,
 * em memória; falha ao gravar nunca afeta a operação, que já foi confirmada.
 */
@Component
class AuditoriaCassandra {

    private static final Logger log = LoggerFactory.getLogger(AuditoriaCassandra.class);

    private final AuditoriaSink destino;

    AuditoriaCassandra(AuditoriaSink destino) {
        this.destino = destino;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void registrar(FatoAuditado fato) {
        try {
            destino.registrar(new RegistroAuditoria(fato.instante(), fato.ator().sub(), fato.ator().papel().name(), fato.acao().name(),
                    fato.acao().recursoTipo().name(), fato.recursoId(), fato.motivo()));
        } catch (RuntimeException e) {
            log.warn("Auditoria não registrada: {}", e.getClass().getSimpleName());
        }
    }
}
