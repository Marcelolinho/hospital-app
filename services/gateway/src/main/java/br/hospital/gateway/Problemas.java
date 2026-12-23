package br.hospital.gateway;

import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

/** Todo erro gerado pelo gateway sai como ProblemDetail (RFC 9457). */
final class Problemas {

    private static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    private Problemas() {
    }

    static Mono<Void> escrever(ServerHttpResponse res, HttpStatusCode status, String detalhe) {
        if (res.isCommitted()) {
            return Mono.empty();
        }
        res.setStatusCode(status);
        res.getHeaders().setContentType(PROBLEM_JSON);
        String titulo = status instanceof HttpStatus s ? s.getReasonPhrase() : "Erro";
        String corpo = "{\"type\":\"about:blank\",\"title\":\"" + titulo + "\",\"status\":" + status.value()
                + (detalhe == null ? "" : ",\"detail\":\"" + detalhe + "\"") + "}";
        return res.writeWith(Mono.just(res.bufferFactory().wrap(corpo.getBytes(StandardCharsets.UTF_8))));
    }
}
