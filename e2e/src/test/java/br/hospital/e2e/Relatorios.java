package br.hospital.e2e;

import io.restassured.response.Response;
import java.time.ZonedDateTime;
import java.util.Map;

/** Pedidos de relatório pelo gateway. */
final class Relatorios {

    private Relatorios() {
    }

    static Response pedir(Keycloak.Usuario usuario, String relatorio, Map<String, String> parametros) {
        return Api.como(usuario).queryParams(parametros).get("/relatorios/" + relatorio);
    }

    static Map<String, String> periodo(ZonedDateTime de, ZonedDateTime ate) {
        return Map.of("de", Horarios.query(de), "ate", Horarios.query(ate));
    }

    /** Pedido do ADMIN que deve dar 200 ({@code de} e {@code ate} ecoados como o mesmo instante). */
    static Response doAdmin(String relatorio, ZonedDateTime de, ZonedDateTime ate) {
        Response r = Verifica.status(pedir(Keycloak.admin(), relatorio, periodo(de, ate)), 200,
                "GET /relatorios/" + relatorio + " de " + de + " até " + ate);
        Horarios.mesmoInstante(r.path("de"), de, "GET /relatorios/" + relatorio + " (campo de)");
        Horarios.mesmoInstante(r.path("ate"), ate, "GET /relatorios/" + relatorio + " (campo ate)");
        return r;
    }
}
