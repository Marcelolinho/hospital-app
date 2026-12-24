package br.hospital.consultas.adapter.out.audit;

import br.hospital.log.AuditoriaSink;
import br.hospital.log.Cassandra;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AuditoriaConfig {

    /** Fila própria, sobre a mesma conexão dos logs. Sem CASSANDRA_CONTACT_POINTS, não faz nada. */
    @Bean
    AuditoriaSink auditoriaSink() {
        return Cassandra.instancia().auditoria();
    }
}
