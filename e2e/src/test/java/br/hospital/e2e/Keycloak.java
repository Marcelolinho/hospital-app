package br.hospital.e2e;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Harness da spec 000: login por password grant e criação de usuário com papel pela Admin API. */
final class Keycloak {

    record Usuario(String sub, String token) {
    }

    private static final String SENHA = "Senha-e2e-1";
    private static final String BASE = Ambiente.KEYCLOAK_URL + "/realms/" + Ambiente.REALM;
    private static final String TOKEN_URL = BASE + "/protocol/openid-connect/token";
    private static final String ADMIN_API = Ambiente.KEYCLOAK_URL + "/admin/realms/" + Ambiente.REALM;

    private Keycloak() {
    }

    /** Token do ADMIN do seed (client "hospital-app", usuário admin/admin). */
    static Usuario loginAdmin() {
        String token = login("admin", "admin");
        return new Usuario(claim(token, "sub"), token);
    }

    private static Usuario adminEmCache;
    private static long adminObtidoEm;

    /** Token do ADMIN reaproveitado por até 60 s, para não repetir o login a cada helper. */
    static synchronized Usuario admin() {
        if (adminEmCache == null || System.currentTimeMillis() - adminObtidoEm > 60_000) {
            adminEmCache = loginAdmin();
            adminObtidoEm = System.currentTimeMillis();
        }
        return adminEmCache;
    }

    /** Diz se o usuário ainda existe no Keycloak (consulta pela Admin API). */
    static boolean usuarioExiste(String id) {
        return given().auth().oauth2(tokenDoHarness()).get(ADMIN_API + "/users/" + id).statusCode() == 200;
    }

    /** Cria um usuário novo com o papel dado e devolve seu sub e token. */
    static Usuario criarUsuario(String papel) {
        String admin = tokenDoHarness();
        String username = papel.toLowerCase() + "-" + UUID.randomUUID();

        Response criacao = given().auth().oauth2(admin).contentType(ContentType.JSON)
                .body(Map.of(
                        "username", username,
                        "email", username + "@e2e.hospital.test",
                        "firstName", "E2E",
                        "lastName", papel,
                        "enabled", true,
                        "emailVerified", true,
                        "credentials", List.of(Map.of("type", "password", "value", SENHA, "temporary", false))))
                .post(ADMIN_API + "/users");
        assertEquals(201, criacao.statusCode(), "Harness: o Keycloak não criou o usuário " + username);
        String id = criacao.header("Location").replaceAll(".*/", "");

        Map<String, Object> role = given().auth().oauth2(admin)
                .get(ADMIN_API + "/roles/" + papel)
                .then().statusCode(200).extract().jsonPath().getMap("$");
        Response mapeamento = given().auth().oauth2(admin).contentType(ContentType.JSON)
                .body(List.of(Map.of("id", role.get("id"), "name", role.get("name"))))
                .post(ADMIN_API + "/users/" + id + "/role-mappings/realm");
        assertEquals(204, mapeamento.statusCode(), "Harness: o Keycloak não atribuiu o papel " + papel);

        String token = login(username, SENHA);
        String sub = claim(token, "sub");
        assertEquals(id, sub, "Harness: o sub do token difere do id do usuário criado");
        return new Usuario(sub, token);
    }

    private static String tokenDoHarness() {
        return given().formParam("grant_type", "client_credentials")
                .formParam("client_id", "e2e-admin").formParam("client_secret", "e2e-secret")
                .post(TOKEN_URL)
                .then().statusCode(200).extract().path("access_token");
    }

    private static String login(String username, String senha) {
        Response r = given().formParam("grant_type", "password").formParam("client_id", "hospital-app")
                .formParam("username", username).formParam("password", senha)
                .post(TOKEN_URL);
        assertEquals(200, r.statusCode(), "Harness: login recusado para " + username + ": " + r.asString());
        String token = r.path("access_token");
        assertNotNull(token, "Harness: a resposta do login não trouxe access_token");
        return token;
    }

    private static String claim(String jwt, String nome) {
        String payload = new String(java.util.Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
        return io.restassured.path.json.JsonPath.from(payload).getString(nome);
    }
}
