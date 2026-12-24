package br.hospital.log;

import com.datastax.oss.driver.api.core.uuid.Uuids;
import java.time.Instant;
import java.util.UUID;

/**
 * Um registro de log pronto para gravar. {@code instante} é o do evento, não o da gravação. O {@code id} (timeuuid) nasce
 * uma vez, com o registro, e é o mesmo em toda tentativa de gravação: o Cassandra pode ter aplicado uma gravação que deu
 * timeout, e com a mesma chave primária regravar é idempotente (uma linha só).
 */
public record RegistroLog(UUID id, Instant instante, String servico, String nivel, String logger, String thread, String mensagem,
                          String excecao) {

    public RegistroLog(Instant instante, String servico, String nivel, String logger, String thread, String mensagem, String excecao) {
        this(Uuids.timeBased(), instante, servico, nivel, logger, thread, mensagem, excecao);
    }
}
