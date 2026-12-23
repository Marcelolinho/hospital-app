package br.hospital.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Erros que escapam das rotas (rota sem destino, destino fora do ar, 404) também em ProblemDetail. */
@Component
@Order(-2)
class ProblemaHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemaHandler.class);

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (ex instanceof ResponseStatusException r) {
            return Problemas.escrever(exchange.getResponse(), r.getStatusCode(), null);
        }
        if (destinoForaDoAr(ex)) {
            log.warn("Destino indisponível: {}", ex.getClass().getSimpleName());
            return Problemas.escrever(exchange.getResponse(), HttpStatus.SERVICE_UNAVAILABLE, "serviço indisponível");
        }
        log.error("Erro inesperado: {}", ex.getClass().getName());
        return Problemas.escrever(exchange.getResponse(), HttpStatus.INTERNAL_SERVER_ERROR, null);
    }

    /** Conexão recusada, nome não resolvido ou conexão fechada no meio: o erro é do destino, não do gateway. */
    private static boolean destinoForaDoAr(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof java.net.ConnectException || t instanceof java.net.UnknownHostException
                    || t instanceof java.nio.channels.ClosedChannelException
                    || t instanceof reactor.netty.http.client.PrematureCloseException) {
                return true;
            }
        }
        return false;
    }
}
