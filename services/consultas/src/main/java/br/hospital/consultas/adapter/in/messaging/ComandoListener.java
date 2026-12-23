package br.hospital.consultas.adapter.in.messaging;

import br.hospital.consultas.application.ComandoAgendar;
import br.hospital.consultas.application.ConsultaService;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class ComandoListener {

    /** O gateway manda também solicitadoEm; o serviço não o usa. */
    record Mensagem(UUID id, UUID medicoId, String pacienteSub, String inicio, String solicitadoEm) {
    }

    private final ConsultaService consultas;
    private final JsonMapper json;

    ComandoListener(ConsultaService consultas, JsonMapper json) {
        this.consultas = consultas;
        this.json = json;
    }

    @KafkaListener(topics = Topicos.COMANDOS)
    void receber(String valor) {
        consultas.processar(ler(valor));
    }

    private ComandoAgendar ler(String valor) {
        try {
            var m = json.readValue(valor, Mensagem.class);
            if (m.id() == null || m.medicoId() == null || m.pacienteSub() == null || m.pacienteSub().isBlank()) {
                throw new ComandoIlegivelException();
            }
            var inicio = OffsetDateTime.parse(m.inicio());
            if (inicio.getYear() < 1 || inicio.getYear() > 9999) { // o Postgres não guarda; o gateway já recusa, isto é defesa
                throw new ComandoIlegivelException();
            }
            return new ComandoAgendar(m.id(), m.medicoId(), m.pacienteSub(), inicio.toInstant());
        } catch (RuntimeException e) {
            // sem a causa: ela repetiria o conteúdo da mensagem no log
            throw new ComandoIlegivelException();
        }
    }
}
