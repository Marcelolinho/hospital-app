package br.hospital.gateway;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Kafka fora do ar (ninguém escuta na porta 1): o gateway não prende a requisição. */
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=localhost:1",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/teste",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/certs",
        "CONSULTAS_URL=http://localhost:1",
        "RELATORIOS_URL=http://localhost:1"})
class AgendarTest {

    @Autowired ApplicationContext contexto;
    WebTestClient web;

    @BeforeEach
    void cliente() {
        web = WebTestClient.bindToApplicationContext(contexto).apply(springSecurity()).configureClient()
                .responseTimeout(Duration.ofSeconds(30)).build();
    }

    private WebTestClient.RequestBodySpec post(String papel) {
        return web.mutateWith(mockJwt().authorities(new SimpleGrantedAuthority("ROLE_" + papel)))
                .post().uri("/consultas").contentType(MediaType.APPLICATION_JSON);
    }

    private static String corpo() {
        return "{\"medicoId\":\"" + UUID.randomUUID() + "\",\"inicio\":\"2100-03-10T14:30:00-03:00\"}";
    }

    @Test
    void kafkaForaDoArDa503EmPoucosSegundos() {
        long inicio = System.nanoTime();

        post("PACIENTE").bodyValue(corpo()).exchange().expectStatus().isEqualTo(503)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

        assertTrue(Duration.ofNanos(System.nanoTime() - inicio).toSeconds() < 10, "deveria falhar em poucos segundos");
    }

    @Test
    void formaInvalidaDa400SemTocarNoKafka() {
        for (String ruim : new String[] {"", "{", "{\"medicoId\":\"x\",\"inicio\":\"2100-03-10T14:30:00-03:00\"}",
                "{\"medicoId\":\"" + UUID.randomUUID() + "\",\"inicio\":\"2100-03-10T14:30:00\"}",
                "{\"medicoId\":\"" + UUID.randomUUID() + "\",\"inicio\":\"+999999999-01-01T10:00:00Z\"}",
                "{\"medicoId\":\"" + UUID.randomUUID() + "\",\"inicio\":\"+10000-01-01T10:00:00Z\"}",
                "{\"medicoId\":\"" + UUID.randomUUID() + "\",\"inicio\":\"-0001-01-01T10:00:00Z\"}",
                "{\"medicoId\":\"" + UUID.randomUUID() + "\",\"inicio\":\"2100-03-10T14:30:00-03:00\",\"extra\":1}"}) {
            post("PACIENTE").bodyValue(ruim).exchange().expectStatus().isBadRequest()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        }
    }

    @Test
    void soOPacienteAgendaEOErroSaiEmProblemDetail() {
        post("ADMIN").bodyValue(corpo()).exchange().expectStatus().isForbidden()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        web.post().uri("/consultas").bodyValue(corpo()).exchange().expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void destinoForaDoArDa503EmProblemDetail() {
        web.mutateWith(mockJwt()).get().uri("/me").exchange().expectStatus().isEqualTo(503)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }
}
