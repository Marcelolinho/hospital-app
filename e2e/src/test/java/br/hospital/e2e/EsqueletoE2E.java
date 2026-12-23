package br.hospital.e2e;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.restassured.response.Response;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 000: caminho e2e, Keycloak, gateway, MS Consultas. */
class EsqueletoE2E {

    private static final String GATEWAY = Ambiente.GATEWAY_URL;

    @Test
    @Tag("E2E-000-01")
    @DisplayName("E2E-000-01 Health check do gateway é público")
    void healthEPublico() {
        Response r = given().get(GATEWAY + "/actuator/health");

        assertEquals(200, r.statusCode(), "GET /actuator/health sem token deveria ser 200");
        assertEquals("UP", r.path("status"), "O status do health check do gateway deveria ser UP");
    }

    @Test
    @Tag("E2E-000-02")
    @DisplayName("E2E-000-02 O ADMIN do seed se autentica e o token chega ao MS Consultas")
    void adminVeASiMesmoEmMe() {
        Keycloak.Usuario admin = Keycloak.loginAdmin();

        Response r = given().auth().oauth2(admin.token()).get(GATEWAY + "/me");

        assertEquals(200, r.statusCode(), "GET /me com token do ADMIN deveria ser 200: " + r.asString());
        assertEquals(List.of("ADMIN"), r.path("papeis"), "Os papéis em /me deveriam ser só ADMIN");
        assertEquals(admin.sub(), r.path("sub"), "O sub em /me deveria ser o do token");
    }

    @ParameterizedTest(name = "papel {0}")
    @ValueSource(strings = {"PACIENTE", "MEDICO"})
    @Tag("E2E-000-03")
    @DisplayName("E2E-000-03 Usuário criado pelo harness faz login e recebe o papel atribuído")
    void usuarioCriadoRecebePapel(String papel) {
        Keycloak.Usuario usuario = Keycloak.criarUsuario(papel);

        Response r = given().auth().oauth2(usuario.token()).get(GATEWAY + "/me");

        assertEquals(200, r.statusCode(), "GET /me com token de " + papel + " deveria ser 200: " + r.asString());
        assertEquals(List.of(papel), r.path("papeis"), "Os papéis em /me deveriam ser só " + papel);
        assertEquals(usuario.sub(), r.path("sub"), "O sub em /me deveria ser o devolvido pelo harness");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"sem cabeçalho Authorization", "Bearer lixo", "assinatura adulterada"})
    @Tag("E2E-000-04")
    @DisplayName("E2E-000-04 /me exige token válido")
    void meExigeTokenValido(String credencial) {
        var requisicao = given();
        switch (credencial) {
            case "Bearer lixo" -> requisicao.header("Authorization", "Bearer lixo");
            case "assinatura adulterada" -> requisicao.auth().oauth2(adulterarAssinatura(Keycloak.loginAdmin().token()));
            default -> { }
        }

        Response r = requisicao.get(GATEWAY + "/me");

        assertEquals(401, r.statusCode(), "GET /me com credencial inválida (" + credencial + ") deveria ser 401");
    }

    /** Troca um caractere do meio da assinatura; mudar só o último pode não alterar os bytes. */
    private static String adulterarAssinatura(String jwt) {
        int inicio = jwt.lastIndexOf('.') + 1;
        int meio = inicio + (jwt.length() - inicio) / 2;
        char novo = jwt.charAt(meio) == 'A' ? 'B' : 'A';
        return jwt.substring(0, meio) + novo + jwt.substring(meio + 1);
    }
}
