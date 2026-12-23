package br.hospital.consultas.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.hospital.consultas.application.ConsultaProcessada;
import br.hospital.consultas.domain.Consulta;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.json.JsonMapper;

/** Um Kafka que bloqueia o send() não pode prender quem publica (a requisição e a conexão do banco). */
class EventoKafkaTest {

    private static final Instant T = Instant.parse("2030-01-01T00:00:00Z");

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final JsonMapper json = JsonMapper.builder().build();

    private static ConsultaProcessada evento(UUID id, boolean cancelada) {
        var agendada = Consulta.agendada(id, UUID.randomUUID(), UUID.randomUUID(), "sub", T.plusSeconds(86400), T);
        return new ConsultaProcessada(cancelada ? agendada.cancelar(true, T) : agendada, T);
    }

    @Test
    void publicarNaoEsperaOKafka() throws Exception {
        var liberar = new CountDownLatch(1);
        when(kafka.send(eq("consultas.eventos"), any(), any())).thenAnswer(i -> {
            liberar.await(); // como o send() sem metadata: bloqueia
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });
        var publicador = new EventoKafka(kafka, json, 10);

        long inicio = System.nanoTime();
        publicador.publicar(evento(UUID.randomUUID(), false));
        publicador.publicar(evento(UUID.randomUUID(), true));
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertTrue(ms < 200, "publicar demorou " + ms + " ms com o Kafka bloqueado");
        liberar.countDown();
        publicador.encerrar();
    }

    @Test
    void filaCheiaDescartaSemBloquearNemLancar() throws Exception {
        var liberar = new CountDownLatch(1);
        when(kafka.send(eq("consultas.eventos"), any(), any())).thenAnswer(i -> {
            liberar.await();
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });
        var publicador = new EventoKafka(kafka, json, 3);

        for (int i = 0; i < 50; i++) {
            publicador.publicar(evento(UUID.randomUUID(), false)); // memória limitada: o excedente é descartado
        }

        liberar.countDown();
        publicador.encerrar();
    }

    @Test
    void mantemAOrdemDosEventosEEnviaOQueSobrouNoEncerramento() throws Exception {
        List<String> enviados = Collections.synchronizedList(new ArrayList<>());
        when(kafka.send(eq("consultas.eventos"), any(), any())).thenAnswer(i -> {
            Thread.sleep(50);
            enviados.add(i.getArgument(2));
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });
        var publicador = new EventoKafka(kafka, json, 10);
        var id = UUID.randomUUID();

        publicador.publicar(evento(id, false));
        publicador.publicar(evento(id, true));
        publicador.encerrar(); // ainda há eventos na fila: são enviados antes de fechar

        assertEquals(2, enviados.size());
        assertTrue(enviados.get(0).contains("AGENDADA") && enviados.get(1).contains("CANCELADA"), enviados.toString());
        assertTrue(enviados.get(1).contains("\"motivo\":null"));
    }
}
