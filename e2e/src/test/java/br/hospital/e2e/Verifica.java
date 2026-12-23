package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.restassured.response.Response;
import java.util.List;
import java.util.Map;

/** Asserts com mensagem que diz o que quebrou. */
final class Verifica {

    private Verifica() {
    }

    /** Confere o status; nos erros de negócio confere também que o corpo é ProblemDetail (RFC 9457). */
    static Response status(Response r, int esperado, String acao) {
        assertEquals(esperado, r.statusCode(),
                acao + " deveria responder " + esperado + ", mas respondeu " + r.statusCode() + ": " + r.asString());
        if (List.of(400, 404, 409, 422).contains(esperado)) {
            String tipo = r.contentType();
            assertTrue(tipo != null && tipo.startsWith("application/problem+json"),
                    acao + " deveria devolver ProblemDetail (application/problem+json), mas o Content-Type foi " + tipo);
        }
        return r;
    }

    static void campo(Response r, String caminho, Object esperado, String acao) {
        assertEquals(esperado, r.path(caminho), acao + ": campo \"" + caminho + "\" difere");
    }

    static void temId(Response r, String acao) {
        assertNotNull(r.path("id"), acao + ": a resposta deveria ter \"id\": " + r.asString());
    }

    static void listaContem(List<Map<String, Object>> lista, String id, String acao) {
        assertNotNull(Api.porId(lista, id), acao + ": a lista deveria conter o id " + id + ", mas tem " + lista);
    }

    static void listaNaoContem(List<Map<String, Object>> lista, String id, String acao) {
        assertEquals(null, Api.porId(lista, id), acao + ": a lista não deveria conter o id " + id);
    }
}
