package br.hospital.e2e;

import io.restassured.response.Response;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Spec 001 e decisoes.md: o papel é checado antes de buscar o recurso (E2E-001-34). */
class PapelAntesDoRecursoE2E {

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos")
    @Tag("E2E-001-34")
    @DisplayName("E2E-001-34 O papel é checado antes da existência do recurso")
    void papelVemAntesDoRecurso(String nomeDoCaso, String ator, String operacao, String caminho) {
        Keycloak.Usuario usuario = Cadastros.ator(ator);
        String url = caminho.replace("{id}", Dados.uuid());

        Response r = switch (operacao) {
            case "PUT" -> Api.como(usuario).body(Map.of("nome", "Qualquer " + Dados.token())).put(url);
            case "GET" -> Api.como(usuario).get(url);
            default -> Api.como(usuario).delete(url);
        };

        Verifica.status(r, 403, operacao + " " + url + " como " + ator + " (uuid que nunca existiu)");
    }

    static Stream<Arguments> casos() {
        return Stream.of(
                Arguments.of("PACIENTE PUT /especialidades/{id}", "PACIENTE", "PUT", "/especialidades/{id}"),
                Arguments.of("MEDICO DELETE /medicos/{id}", "MEDICO", "DELETE", "/medicos/{id}"),
                Arguments.of("MEDICO GET /pacientes/{id}", "MEDICO", "GET", "/pacientes/{id}"),
                Arguments.of("PACIENTE DELETE /pacientes/{id}", "PACIENTE", "DELETE", "/pacientes/{id}"));
    }
}
