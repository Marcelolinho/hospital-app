package br.hospital.e2e;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import io.restassured.response.Response;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.core.ConditionTimeoutException;

/** Pedido e leitura de consultas pelo gateway. */
final class Consultas {

    private Consultas() {
    }

    static String solicitar(Keycloak.Usuario paciente, String medicoId, ZonedDateTime inicio) {
        return solicitar(paciente, medicoId, Horarios.iso(inicio));
    }

    /** POST /consultas bem-sucedido: confere 202 e SOLICITADA e devolve o id. */
    static String solicitar(Keycloak.Usuario paciente, String medicoId, String inicio) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("medicoId", medicoId);
        corpo.put("inicio", inicio);
        Response r = Verifica.status(Api.como(paciente).body(corpo).post("/consultas"), 202,
                "POST /consultas (medicoId " + medicoId + ", inicio " + inicio + ")");
        Verifica.campo(r, "status", "SOLICITADA", "POST /consultas");
        Verifica.temId(r, "POST /consultas");
        return r.path("id");
    }

    /**
     * Repete GET /consultas/{id} enquanto vier 404, por até 30 s. Qualquer outro status que não 200 falha na hora.
     */
    static Response aguardar(Keycloak.Usuario leitor, String id) {
        AtomicReference<Response> ultima = new AtomicReference<>();
        try {
            await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(250)).until(() -> {
                Response r = Api.como(leitor).get("/consultas/" + id);
                ultima.set(r);
                if (r.statusCode() != 200 && r.statusCode() != 404) {
                    fail("GET /consultas/" + id + " deveria responder 200 ou 404 enquanto processa, mas respondeu "
                            + r.statusCode() + ": " + r.asString());
                }
                return r.statusCode() == 200;
            });
        } catch (ConditionTimeoutException e) {
            fail("A consulta " + id + " não foi processada em 30 s: GET /consultas/" + id + " seguiu em 404");
        }
        return ultima.get();
    }

    static Response processar(Keycloak.Usuario paciente, String medicoId, ZonedDateTime inicio) {
        return aguardar(paciente, solicitar(paciente, medicoId, inicio));
    }

    /** Agenda e confere que ficou AGENDADA; devolve o id. */
    static String agendar(Keycloak.Usuario paciente, String medicoId, ZonedDateTime inicio) {
        Response r = processar(paciente, medicoId, inicio);
        assertEquals("AGENDADA", r.path("status"),
                "Pré-condição: a consulta deveria ficar AGENDADA, mas veio " + r.asString());
        return r.path("id");
    }

    /** POST /consultas/{id}/cancelar, sem conferir o status. */
    static Response cancelar(Keycloak.Usuario usuario, String id) {
        return Api.como(usuario).post("/consultas/" + id + "/cancelar");
    }

    static void confere(Response r, String status, String motivo, String acao) {
        Verifica.campo(r, "status", status, acao);
        Verifica.campo(r, "motivo", motivo, acao);
    }

    static Response listar(Keycloak.Usuario usuario, Map<String, ?> parametros) {
        return Verifica.status(Api.como(usuario).queryParams(parametros).get("/consultas"), 200,
                "GET /consultas " + parametros);
    }

    /** Listagem do dia inteiro (meia-noite a meia-noite em São Paulo). */
    static Response listarDia(Keycloak.Usuario usuario, ZonedDateTime dia) {
        return listar(usuario, Map.of("de", Horarios.query(dia), "ate", Horarios.query(dia.plusDays(1))));
    }

    static List<String> ids(Response r) {
        return r.path("content.id");
    }
}
