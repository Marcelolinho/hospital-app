package br.hospital.e2e;

import static io.restassured.RestAssured.given;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.List;
import java.util.Map;

/** Requisições ao gateway: com o token do usuário, ou sem token quando o usuário é null. */
final class Api {

    private Api() {
    }

    static RequestSpecification como(Keycloak.Usuario usuario) {
        RequestSpecification spec = given().baseUri(Ambiente.GATEWAY_URL).contentType(ContentType.JSON);
        return usuario == null ? spec : spec.auth().oauth2(usuario.token());
    }

    /** Corpo de uma resposta que é uma lista JSON. */
    static List<Map<String, Object>> lista(Response r) {
        return r.jsonPath().getList("$");
    }

    /** Item da lista com o id dado, ou null. */
    static Map<String, Object> porId(List<Map<String, Object>> lista, String id) {
        return lista.stream().filter(i -> id.equals(i.get("id"))).findFirst().orElse(null);
    }

    static int posicao(List<Map<String, Object>> lista, String id) {
        for (int i = 0; i < lista.size(); i++) {
            if (id.equals(lista.get(i).get("id"))) {
                return i;
            }
        }
        return -1;
    }
}
