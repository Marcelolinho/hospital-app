package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.e2e.Cadastros.Especialidade;
import io.restassured.response.Response;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 001: especialidades (E2E-001-01 a 10). */
class EspecialidadeE2E {

    private final Keycloak.Usuario admin = Keycloak.admin();

    @Test
    @Tag("E2E-001-01")
    @DisplayName("E2E-001-01 ADMIN cria uma especialidade")
    void adminCriaEspecialidade() {
        String nome = "Cardiologia " + Dados.token();

        Response r = Verifica.status(Api.como(admin).body(Map.of("nome", nome)).post("/especialidades"), 201,
                "POST /especialidades");

        Verifica.temId(r, "POST /especialidades");
        Verifica.campo(r, "nome", nome, "POST /especialidades");
        Response lista = Verifica.status(Api.como(admin).get("/especialidades"), 200, "GET /especialidades");
        Verifica.listaContem(Api.lista(lista), r.path("id"), "GET /especialidades após criar");
    }

    @ParameterizedTest(name = "papel {0}")
    @ValueSource(strings = {"ADMIN", "MEDICO", "PACIENTE"})
    @Tag("E2E-001-02")
    @DisplayName("E2E-001-02 Qualquer papel lê as especialidades, ordenadas por nome")
    void qualquerPapelLeEspecialidadesOrdenadas(String papel) {
        Especialidade beta = Cadastros.especialidade("Beta");
        Especialidade alfa = Cadastros.especialidade("Alfa");

        Response r = Verifica.status(Api.como(Cadastros.ator(papel)).get("/especialidades"), 200,
                "GET /especialidades como " + papel);

        List<Map<String, Object>> lista = Api.lista(r);
        Verifica.listaContem(lista, alfa.id(), "GET /especialidades como " + papel);
        Verifica.listaContem(lista, beta.id(), "GET /especialidades como " + papel);
        assertTrue(Api.posicao(lista, alfa.id()) < Api.posicao(lista, beta.id()),
                "\"" + alfa.nome() + "\" deveria aparecer antes de \"" + beta.nome() + "\" (ordem por nome)");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"igual", "MAIÚSCULAS", "minúsculas"})
    @Tag("E2E-001-03")
    @DisplayName("E2E-001-03 Nome de especialidade duplicado é recusado sem diferenciar maiúsculas")
    void nomeDuplicadoSemDiferenciarMaiusculas(String variacao) {
        Especialidade existente = Cadastros.especialidade("Neurologia");
        String nome = switch (variacao) {
            case "MAIÚSCULAS" -> existente.nome().toUpperCase();
            case "minúsculas" -> existente.nome().toLowerCase();
            default -> existente.nome();
        };

        Response r = Api.como(admin).body(Map.of("nome", nome)).post("/especialidades");

        Verifica.status(r, 409, "POST /especialidades com nome duplicado \"" + nome + "\"");
    }

    @Test
    @Tag("E2E-001-04")
    @DisplayName("E2E-001-04 ADMIN renomeia uma especialidade")
    void adminRenomeiaEspecialidade() {
        Especialidade e = Cadastros.especialidade("Ortopedia");
        String novo = "Traumatologia " + Dados.token();

        Response r = Verifica.status(Api.como(admin).body(Map.of("nome", novo)).put("/especialidades/" + e.id()), 200,
                "PUT /especialidades/{id}");

        Verifica.campo(r, "nome", novo, "PUT /especialidades/{id}");
        Map<String, Object> naLista = Api.porId(
                Api.lista(Verifica.status(Api.como(admin).get("/especialidades"), 200, "GET /especialidades")), e.id());
        assertEquals(novo, naLista == null ? null : naLista.get("nome"),
                "GET /especialidades deveria mostrar o nome novo para o id " + e.id());
    }

    @Test
    @Tag("E2E-001-05")
    @DisplayName("E2E-001-05 Renomear para o nome de outra especialidade ativa é recusado")
    void renomearParaNomeDeOutraEhRecusado() {
        Especialidade pediatria = Cadastros.especialidade("Pediatria");
        Especialidade geriatria = Cadastros.especialidade("Geriatria");

        Response r = Api.como(admin).body(Map.of("nome", pediatria.nome().toUpperCase()))
                .put("/especialidades/" + geriatria.id());

        Verifica.status(r, 409, "PUT /especialidades/{id} com o nome de outra especialidade");
    }

    @Test
    @Tag("E2E-001-06")
    @DisplayName("E2E-001-06 Excluir especialidade sem uso a remove e libera o nome")
    void excluirEspecialidadeSemUsoLiberaONome() {
        Especialidade e = Cadastros.especialidade("Dermatologia");

        Verifica.status(Api.como(admin).delete("/especialidades/" + e.id()), 204, "DELETE /especialidades/{id}");

        List<Map<String, Object>> lista = Api.lista(
                Verifica.status(Api.como(admin).get("/especialidades"), 200, "GET /especialidades"));
        Verifica.listaNaoContem(lista, e.id(), "GET /especialidades após excluir");
        Especialidade nova = Cadastros.especialidadeComNome(e.nome());
        assertTrue(!nova.id().equals(e.id()), "Recadastrar o nome excluído deveria gerar um id novo");
    }

    @Test
    @Tag("E2E-001-07")
    @DisplayName("E2E-001-07 Especialidade usada por médico ativo não pode ser excluída")
    void especialidadeEmUsoNaoSeExclui() {
        Especialidade e = Cadastros.especialidade("Urologia");
        Cadastros.Medico m = Cadastros.medico(e);

        Verifica.status(Api.como(admin).delete("/especialidades/" + e.id()), 409,
                "DELETE de especialidade usada por médico ativo");

        Cadastros.excluirMedico(m.id());
        Verifica.status(Api.como(admin).delete("/especialidades/" + e.id()), 204,
                "DELETE da especialidade depois de excluir o médico");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos08")
    @Tag("E2E-001-08")
    @DisplayName("E2E-001-08 Especialidade inexistente ou excluída dá 404; id que não é UUID dá 400")
    void especialidadeInexistenteOuIdInvalido(String nomeDoCaso, String situacao, String operacao, int status) {
        String id;
        switch (situacao) {
            case "excluída" -> {
                id = Cadastros.especialidade("Excluida").id();
                Cadastros.excluirEspecialidade(id);
            }
            case "não-é-uuid" -> id = "não-é-uuid";
            default -> {
                Cadastros.especialidade("Sentinela"); // prova que a rota existe: o 404 abaixo vem da regra
                id = Dados.uuid();
            }
        }

        Response r = "PUT".equals(operacao)
                ? Api.como(admin).body(Map.of("nome", "Qualquer " + Dados.token())).put("/especialidades/" + id)
                : Api.como(admin).delete("/especialidades/" + id);

        Verifica.status(r, status, operacao + " /especialidades/" + id + " (" + situacao + ")");
    }

    static Stream<Arguments> casos08() {
        return Stream.of(
                Arguments.of("nunca existente, PUT", "nunca existente", "PUT", 404),
                Arguments.of("nunca existente, DELETE", "nunca existente", "DELETE", 404),
                Arguments.of("excluída, PUT", "excluída", "PUT", 404),
                Arguments.of("excluída, DELETE", "excluída", "DELETE", 404),
                Arguments.of("não-é-uuid, PUT", "não-é-uuid", "PUT", 400),
                Arguments.of("não-é-uuid, DELETE", "não-é-uuid", "DELETE", 400));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos09")
    @Tag("E2E-001-09")
    @DisplayName("E2E-001-09 Corpo inválido em especialidade dá 400")
    void corpoInvalidoEmEspecialidade(String nomeDoCaso, String metodo, String corpo) {
        String json = corpo.replace("<token>", Dados.token());
        String caminho = "PUT".equals(metodo) ? "/especialidades/" + Cadastros.especialidade("Existente").id()
                : "/especialidades";

        Response r = "PUT".equals(metodo) ? Api.como(admin).body(json).put(caminho)
                : Api.como(admin).body(json).post(caminho);

        Verifica.status(r, 400, metodo + " " + caminho + " com o corpo " + json);
    }

    static Stream<Arguments> casos09() {
        return Stream.of(
                Arguments.of("POST {}", "POST", "{}"),
                Arguments.of("POST nome vazio", "POST", "{\"nome\": \"\"}"),
                Arguments.of("POST nome só espaços", "POST", "{\"nome\": \"   \"}"),
                Arguments.of("POST campo desconhecido", "POST", "{\"nome\": \"X <token>\", \"extra\": 1}"),
                Arguments.of("POST JSON malformado", "POST", "{\"nome\": \"X <token>\""),
                Arguments.of("PUT {}", "PUT", "{}"),
                Arguments.of("PUT nome só espaços", "PUT", "{\"nome\": \"   \"}"),
                Arguments.of("PUT campo desconhecido", "PUT", "{\"nome\": \"X <token>\", \"extra\": 1}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos10")
    @Tag("E2E-001-10")
    @DisplayName("E2E-001-10 Só o ADMIN escreve especialidades")
    void soAdminEscreveEspecialidades(String nomeDoCaso, String ator, String operacao, int status) {
        Especialidade existente = Cadastros.especialidade("Existente");
        Keycloak.Usuario usuario = Cadastros.ator(ator);
        String novoNome = "Outra " + Dados.token();
        String id = existente.id();

        Response r = switch (operacao) {
            case "POST" -> Api.como(usuario).body(Map.of("nome", novoNome)).post("/especialidades");
            case "PUT" -> Api.como(usuario).body(Map.of("nome", novoNome)).put("/especialidades/" + id);
            case "DELETE" -> Api.como(usuario).delete("/especialidades/" + id);
            default -> Api.como(usuario).get("/especialidades");
        };

        Verifica.status(r, status, operacao + " /especialidades como " + ator);
        Map<String, Object> depois = Api.porId(
                Api.lista(Verifica.status(Api.como(admin).get("/especialidades"), 200, "GET /especialidades")), id);
        assertEquals(existente.nome(), depois == null ? null : depois.get("nome"),
                "A especialidade existente deveria continuar com o nome original");
    }

    static Stream<Arguments> casos10() {
        return Stream.of(
                Arguments.of("MEDICO POST", "MEDICO", "POST", 403),
                Arguments.of("MEDICO PUT", "MEDICO", "PUT", 403),
                Arguments.of("MEDICO DELETE", "MEDICO", "DELETE", 403),
                Arguments.of("PACIENTE POST", "PACIENTE", "POST", 403),
                Arguments.of("PACIENTE PUT", "PACIENTE", "PUT", 403),
                Arguments.of("PACIENTE DELETE", "PACIENTE", "DELETE", 403),
                Arguments.of("sem token POST", "SEM_TOKEN", "POST", 401),
                Arguments.of("sem token GET", "SEM_TOKEN", "GET", 401));
    }
}
