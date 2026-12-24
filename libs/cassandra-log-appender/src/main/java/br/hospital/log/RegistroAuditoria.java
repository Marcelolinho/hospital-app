package br.hospital.log;

import com.datastax.oss.driver.api.core.uuid.Uuids;
import java.time.Instant;
import java.util.UUID;

/**
 * Só identificadores: nunca nome, CPF, CRM nem telefone. {@code motivo} só em CONSULTA_REJEITADA. O {@code id} (timeuuid)
 * nasce uma vez, com o registro, e é reutilizado em toda tentativa de gravação (regravar com a mesma chave é idempotente).
 */
public record RegistroAuditoria(UUID id, Instant instante, String atorSub, String atorPapel, String acao, String recursoTipo,
                                UUID recursoId, String motivo) {

    public RegistroAuditoria(Instant instante, String atorSub, String atorPapel, String acao, String recursoTipo, UUID recursoId,
                             String motivo) {
        this(Uuids.timeBased(), instante, atorSub, atorPapel, acao, recursoTipo, recursoId, motivo);
    }
}
