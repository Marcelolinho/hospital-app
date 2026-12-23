package br.hospital.gateway;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.json.JsonMapper;

/**
 * POST /consultas: valida só a forma, gera o id, publica o comando e responde 202 depois da confirmação do broker.
 * Rota funcional, para que GET /consultas e o resto sigam para o MS Consultas pelo roteamento.
 */
@Configuration
class AgendarHandler {

    record Pedido(String medicoId, String inicio) {
    }

    private static final Logger log = LoggerFactory.getLogger(AgendarHandler.class);
    private static final Pattern UUID_CANONICO = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final String COMANDOS = "consultas.comandos";
    private static final Duration LIMITE = Duration.ofSeconds(5);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    AgendarHandler(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @Bean
    RouterFunction<ServerResponse> agendar() {
        return RouterFunctions.route().POST("/consultas", this::agendar).build();
    }

    private Mono<ServerResponse> agendar(ServerRequest req) {
        return req.bodyToMono(String.class).defaultIfEmpty("")
                .flatMap(corpo -> req.principal().cast(JwtAuthenticationToken.class)
                        .flatMap(auth -> publicar(corpo, auth.getToken().getSubject())));
    }

    private Mono<ServerResponse> publicar(String corpo, String sub) {
        Pedido pedido;
        try {
            pedido = validar(json.readValue(corpo, Pedido.class));
        } catch (RuntimeException e) {
            return problema(HttpStatus.BAD_REQUEST, "corpo inválido: medicoId (uuid) e inicio (ISO-8601 com offset)");
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> comando = new LinkedHashMap<>();
        comando.put("id", id);
        comando.put("medicoId", pedido.medicoId());
        comando.put("pacienteSub", sub);
        comando.put("inicio", pedido.inicio());
        comando.put("solicitadoEm", Instant.now().toString());
        String valor = json.writeValueAsString(comando);

        // send() pode bloquear na busca de metadata com o broker fora do ar: sai do event loop e tem prazo
        return Mono.fromCallable(() -> kafka.send(COMANDOS, id.toString(), valor))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(Mono::fromFuture)
                .timeout(LIMITE)
                .then(Mono.defer(() -> ServerResponse.accepted().contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(Map.of("id", id, "status", "SOLICITADA"))))
                .onErrorResume(e -> {
                    log.warn("Comando {} não publicado: {}", id, e.getClass().getSimpleName());
                    return problema(HttpStatus.SERVICE_UNAVAILABLE, "fila indisponível, tente novamente");
                });
    }

    private static Pedido validar(Pedido p) {
        if (p == null || p.medicoId() == null || !UUID_CANONICO.matcher(p.medicoId()).matches() || p.inicio() == null) {
            throw new IllegalArgumentException();
        }
        try {
            var inicio = OffsetDateTime.parse(p.inicio()); // exige offset
            if (inicio.getYear() < 1 || inicio.getYear() > 9999) { // o Postgres não guarda datas muito além: seria 202 e nunca processada
                throw new IllegalArgumentException();
            }
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException();
        }
        return p;
    }

    private static Mono<ServerResponse> problema(HttpStatus status, String detalhe) {
        return ServerResponse.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyValue(Map.of("type", "about:blank", "title", status.getReasonPhrase(), "status", status.value(),
                        "detail", detalhe));
    }
}
