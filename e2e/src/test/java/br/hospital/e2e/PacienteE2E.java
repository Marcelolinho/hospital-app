package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.e2e.Cadastros.Paciente;
import io.restassured.response.Response;
import java.util.LinkedHashMap;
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

/** Spec 001: pacientes (E2E-001-21 a 33). */
class PacienteE2E {

    private static final Object AUSENTE = new Object();

    private final Keycloak.Usuario admin = Keycloak.admin();

    private Map<String, Object> corpoPut(String nome, String telefone) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", nome);
        corpo.put("telefone", telefone);
        return corpo;
    }

    private Response meu(Keycloak.Usuario usuario) {
        return Verifica.status(Api.como(usuario).get("/pacientes/me"), 200, "GET /pacientes/me");
    }

    @Test
    @Tag("E2E-001-21")
    @DisplayName("E2E-001-21 PACIENTE cria e lê o próprio cadastro")
    void pacienteCriaELeOProprioCadastro() {
        Keycloak.Usuario usuario = Cadastros.usuarioPaciente();
        Map<String, Object> corpo = Cadastros.corpoPaciente();

        Response r = Verifica.status(Api.como(usuario).body(corpo).post("/pacientes/me"), 201, "POST /pacientes/me");

        Verifica.temId(r, "POST /pacientes/me");
        for (String campo : List.of("nome", "cpf", "telefone")) {
            Verifica.campo(r, campo, corpo.get(campo), "POST /pacientes/me");
        }
        Response lido = meu(usuario);
        assertEquals(r.<Object>path("id"), lido.<Object>path("id"), "GET /pacientes/me deveria devolver o mesmo id");
        for (String campo : List.of("nome", "cpf", "telefone")) {
            Verifica.campo(lido, campo, corpo.get(campo), "GET /pacientes/me");
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"o próprio PACIENTE A, com CPF inédito", "PACIENTE B, com o CPF do A"})
    @Tag("E2E-001-22")
    @DisplayName("E2E-001-22 CPF repetido ou segundo cadastro do mesmo usuário dá 409")
    void cpfRepetidoOuSegundoCadastro(String caso) {
        Paciente a = Cadastros.paciente();
        boolean mesmoUsuario = caso.startsWith("o próprio");
        Keycloak.Usuario ator = mesmoUsuario ? a.usuario() : Cadastros.usuarioPaciente();
        Map<String, Object> corpo = Cadastros.corpoPaciente();
        if (!mesmoUsuario) {
            corpo.put("cpf", a.cpf());
        }

        Response r = Api.como(ator).body(corpo).post("/pacientes/me");

        Verifica.status(r, 409, "POST /pacientes/me (" + caso + ")");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos23")
    @Tag("E2E-001-23")
    @DisplayName("E2E-001-23 Dados inválidos no cadastro de paciente dão 400")
    void dadosInvalidosNoCadastroDePaciente(String nomeDoCaso, String campo, Object valor) {
        Keycloak.Usuario usuario = Cadastros.usuarioPaciente();
        Map<String, Object> corpo = Cadastros.corpoPaciente();
        if (valor == AUSENTE) {
            corpo.remove(campo);
        } else {
            corpo.put(campo, valor);
        }

        Response r = Api.como(usuario).body(corpo).post("/pacientes/me");

        Verifica.status(r, 400, "POST /pacientes/me com " + nomeDoCaso + " e os demais campos válidos");
        Verifica.status(Api.como(usuario).get("/pacientes/me"), 404, "GET /pacientes/me após o cadastro recusado");
    }

    static Stream<Arguments> casos23() {
        return Stream.of(
                Arguments.of("cpf com 10 dígitos", "cpf", "5299822472"),
                Arguments.of("cpf com 12 dígitos", "cpf", "529982247250"),
                Arguments.of("cpf com dígito verificador errado", "cpf", "52998224726"),
                Arguments.of("cpf com máscara", "cpf", "529.982.247-25"),
                Arguments.of("cpf com letra", "cpf", "5299822472a"),
                Arguments.of("cpf ausente", "cpf", AUSENTE),
                Arguments.of("telefone sem +55", "telefone", "11999990000"),
                Arguments.of("telefone com máscara", "telefone", "+55 11 99999-0000"),
                Arguments.of("telefone ausente", "telefone", AUSENTE),
                Arguments.of("nome ausente", "nome", AUSENTE),
                Arguments.of("nome vazio", "nome", ""),
                Arguments.of("nome só espaços", "nome", "   "),
                Arguments.of("campo desconhecido", "extra", 1));
    }

    @Test
    @Tag("E2E-001-24")
    @DisplayName("E2E-001-24 PACIENTE edita nome e telefone do próprio cadastro")
    void pacienteEditaOProprioCadastro() {
        Paciente p = Cadastros.paciente();
        String nome = "João Novo " + Dados.token();
        String telefone = Dados.telefone();

        Response r = Verifica.status(Api.como(p.usuario()).body(corpoPut(nome, telefone)).put("/pacientes/me"), 200,
                "PUT /pacientes/me");

        for (Response resp : List.of(r, meu(p.usuario()))) {
            Verifica.campo(resp, "nome", nome, "nome após PUT /pacientes/me");
            Verifica.campo(resp, "telefone", telefone, "telefone após PUT /pacientes/me");
            Verifica.campo(resp, "id", p.id(), "id após PUT /pacientes/me");
            Verifica.campo(resp, "cpf", p.cpf(), "cpf após PUT /pacientes/me");
        }
    }

    @ParameterizedTest(name = "campo {0}")
    @ValueSource(strings = {"cpf", "sub", "extra"})
    @Tag("E2E-001-25")
    @DisplayName("E2E-001-25 Campos imutáveis ou desconhecidos no PUT de paciente dão 400")
    void camposImutaveisNoPutDePaciente(String campo) {
        Paciente p = Cadastros.paciente();
        Map<String, Object> corpo = corpoPut("João Novo " + Dados.token(), Dados.telefone());
        corpo.put(campo, switch (campo) {
            case "cpf" -> Dados.cpf();
            case "sub" -> Dados.uuid();
            default -> 1;
        });

        Response r = Api.como(p.usuario()).body(corpo).put("/pacientes/me");

        Verifica.status(r, 400, "PUT /pacientes/me com o campo " + campo);
        Response depois = meu(p.usuario());
        Verifica.campo(depois, "nome", p.nome(), "nome após o PUT recusado");
        Verifica.campo(depois, "telefone", p.telefone(), "telefone após o PUT recusado");
        Verifica.campo(depois, "cpf", p.cpf(), "cpf após o PUT recusado");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    @Tag("E2E-001-26")
    @DisplayName("E2E-001-26 Paciente sem cadastro recebe 404 em /pacientes/me")
    void pacienteSemCadastroRecebe404(String operacao) {
        Keycloak.Usuario usuario = Cadastros.usuarioPaciente();

        Response r = switch (operacao) {
            case "GET" -> Api.como(usuario).get("/pacientes/me");
            case "PUT" -> Api.como(usuario).body(corpoPut("João " + Dados.token(), Dados.telefone())).put("/pacientes/me");
            default -> Api.como(usuario).delete("/pacientes/me");
        };

        Verifica.status(r, 404, operacao + " /pacientes/me sem cadastro");
        // prova que o 404 vem da regra e não de rota ausente: o mesmo usuário consegue se cadastrar
        Cadastros.paciente(usuario, Cadastros.corpoPaciente());
    }

    @Test
    @Tag("E2E-001-27")
    @DisplayName("E2E-001-27 Excluir o cadastro o apaga das leituras e permite recadastrar CPF e usuário")
    void excluirCadastroPermiteRecadastrar() {
        Paciente p = Cadastros.paciente();

        Verifica.status(Api.como(p.usuario()).delete("/pacientes/me"), 204, "DELETE /pacientes/me");

        Verifica.status(Api.como(p.usuario()).get("/pacientes/me"), 404, "GET /pacientes/me após excluir");
        Verifica.status(Api.como(p.usuario()).body(corpoPut("Novo " + Dados.token(), Dados.telefone()))
                .put("/pacientes/me"), 404, "PUT /pacientes/me após excluir");
        Map<String, Object> corpo = Cadastros.corpoPaciente();
        corpo.put("cpf", p.cpf());
        Response novo = Verifica.status(Api.como(p.usuario()).body(corpo).post("/pacientes/me"), 201,
                "POST /pacientes/me com o CPF e o usuário do cadastro excluído");
        assertNotEquals(p.id(), novo.path("id"), "O recadastro deveria ter um id novo");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos28")
    @Tag("E2E-001-28")
    @DisplayName("E2E-001-28 Só o próprio PACIENTE usa /pacientes/me")
    void soOPacienteUsaMe(String nomeDoCaso, String ator, String operacao) {
        Keycloak.Usuario usuario = Cadastros.ator(ator);

        Response r = switch (operacao) {
            case "POST" -> Api.como(usuario).body(Cadastros.corpoPaciente()).post("/pacientes/me");
            case "GET" -> Api.como(usuario).get("/pacientes/me");
            case "PUT" -> Api.como(usuario).body(corpoPut("João " + Dados.token(), Dados.telefone())).put("/pacientes/me");
            default -> Api.como(usuario).delete("/pacientes/me");
        };

        Verifica.status(r, 403, operacao + " /pacientes/me como " + ator);
    }

    static Stream<Arguments> casos28() {
        return Stream.of(
                Arguments.of("ADMIN POST", "ADMIN", "POST"),
                Arguments.of("ADMIN GET", "ADMIN", "GET"),
                Arguments.of("ADMIN PUT", "ADMIN", "PUT"),
                Arguments.of("ADMIN DELETE", "ADMIN", "DELETE"),
                Arguments.of("MEDICO POST", "MEDICO", "POST"),
                Arguments.of("MEDICO GET", "MEDICO", "GET"));
    }

    @Test
    @Tag("E2E-001-29")
    @DisplayName("E2E-001-29 ADMIN lê e edita qualquer paciente por id")
    void adminLeEEditaPacientePorId() {
        Paciente p = Cadastros.paciente();

        Response lido = Verifica.status(Api.como(admin).get("/pacientes/" + p.id()), 200, "GET /pacientes/{id}");
        Verifica.campo(lido, "nome", p.nome(), "GET /pacientes/{id}");
        Verifica.campo(lido, "cpf", p.cpf(), "GET /pacientes/{id}");
        Verifica.campo(lido, "telefone", p.telefone(), "GET /pacientes/{id}");

        String nome = "Editado " + Dados.token();
        String telefone = Dados.telefone();
        Response editado = Verifica.status(
                Api.como(admin).body(corpoPut(nome, telefone)).put("/pacientes/" + p.id()), 200, "PUT /pacientes/{id}");
        Verifica.campo(editado, "nome", nome, "PUT /pacientes/{id}");
        Verifica.campo(editado, "telefone", telefone, "PUT /pacientes/{id}");
        Response doPaciente = meu(p.usuario());
        Verifica.campo(doPaciente, "nome", nome, "GET /pacientes/me após o PUT do ADMIN");
        Verifica.campo(doPaciente, "telefone", telefone, "GET /pacientes/me após o PUT do ADMIN");
    }

    @Test
    @Tag("E2E-001-30")
    @DisplayName("E2E-001-30 ADMIN exclui um paciente por id")
    void adminExcluiPacientePorId() {
        Paciente p = Cadastros.paciente();

        Verifica.status(Api.como(admin).delete("/pacientes/" + p.id()), 204, "DELETE /pacientes/{id}");

        Verifica.status(Api.como(admin).get("/pacientes/" + p.id()), 404, "GET /pacientes/{id} após excluir");
        Verifica.status(Api.como(p.usuario()).get("/pacientes/me"), 404, "GET /pacientes/me após o ADMIN excluir");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos31")
    @Tag("E2E-001-31")
    @DisplayName("E2E-001-31 Paciente inexistente ou excluído dá 404 para o ADMIN; id que não é UUID dá 400")
    void pacienteInexistenteOuIdInvalido(String nomeDoCaso, String situacao, String operacao, int status) {
        String id;
        switch (situacao) {
            case "excluído" -> {
                id = Cadastros.paciente().id();
                Verifica.status(Api.como(admin).delete("/pacientes/" + id), 204, "Pré-condição: DELETE /pacientes/" + id);
            }
            case "não-é-uuid" -> id = "não-é-uuid";
            default -> {
                Cadastros.paciente(); // prova que a rota existe: o 404 abaixo vem da regra
                id = Dados.uuid();
            }
        }

        Response r = switch (operacao) {
            case "GET" -> Api.como(admin).get("/pacientes/" + id);
            case "PUT" -> Api.como(admin).body(corpoPut("Novo " + Dados.token(), Dados.telefone())).put("/pacientes/" + id);
            default -> Api.como(admin).delete("/pacientes/" + id);
        };

        Verifica.status(r, status, operacao + " /pacientes/" + id + " (" + situacao + ")");
    }

    static Stream<Arguments> casos31() {
        return Stream.of(
                Arguments.of("nunca existente, GET", "nunca existente", "GET", 404),
                Arguments.of("nunca existente, PUT", "nunca existente", "PUT", 404),
                Arguments.of("nunca existente, DELETE", "nunca existente", "DELETE", 404),
                Arguments.of("excluído, PUT", "excluído", "PUT", 404),
                Arguments.of("excluído, DELETE", "excluído", "DELETE", 404),
                Arguments.of("não-é-uuid, GET", "não-é-uuid", "GET", 400),
                Arguments.of("não-é-uuid, PUT", "não-é-uuid", "PUT", 400),
                Arguments.of("não-é-uuid, DELETE", "não-é-uuid", "DELETE", 400));
    }

    @Test
    @Tag("E2E-001-32")
    @DisplayName("E2E-001-32 ADMIN lista pacientes paginados")
    void adminListaPacientesPaginados() {
        Cadastros.paciente();
        Cadastros.paciente();
        Cadastros.paciente();

        Response r = Verifica.status(Api.como(admin).get("/pacientes?page=0&size=2"), 200, "GET /pacientes?page=0&size=2");

        assertEquals(2, r.<List<?>>path("content").size(), "\"content\" deveria ter exatamente 2 itens");
        Verifica.campo(r, "page", 0, "GET /pacientes?page=0&size=2");
        Verifica.campo(r, "size", 2, "GET /pacientes?page=0&size=2");
        long total = ((Number) r.path("totalElements")).longValue();
        assertTrue(total >= 3, "\"totalElements\" deveria ser no mínimo 3, mas foi " + total);
        assertEquals((total + 1) / 2, ((Number) r.path("totalPages")).longValue(),
                "\"totalPages\" deveria ser o teto de totalElements/2");

        Response grande = Verifica.status(Api.como(admin).get("/pacientes?page=0&size=100"), 200,
                "GET /pacientes?page=0&size=100");
        assertTrue(grande.<List<?>>path("content").size() <= 100, "\"content\" deveria ter no máximo 100 itens");
        Verifica.campo(grande, "size", 100, "GET /pacientes?page=0&size=100");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos33")
    @Tag("E2E-001-33")
    @DisplayName("E2E-001-33 Só o ADMIN lê pacientes de outros")
    void soAdminLePacientesDeOutros(String nomeDoCaso, String ator, String operacao, int status) {
        Paciente b = Cadastros.paciente();
        Keycloak.Usuario usuario = "PACIENTE".equals(ator) ? Cadastros.paciente().usuario() : Cadastros.ator(ator);

        Response r = switch (operacao) {
            case "LISTA" -> Api.como(usuario).get("/pacientes");
            case "GET" -> Api.como(usuario).get("/pacientes/" + b.id());
            case "PUT" -> Api.como(usuario).body(corpoPut("Invasor " + Dados.token(), Dados.telefone()))
                    .put("/pacientes/" + b.id());
            default -> Api.como(usuario).delete("/pacientes/" + b.id());
        };

        Verifica.status(r, status, operacao + " de paciente alheio como " + ator);
        Response depois = meu(b.usuario());
        Verifica.campo(depois, "nome", b.nome(), "nome do paciente B após a tentativa alheia");
    }

    static Stream<Arguments> casos33() {
        return Stream.of(
                Arguments.of("PACIENTE A, GET /pacientes", "PACIENTE", "LISTA", 403),
                Arguments.of("PACIENTE A, GET /pacientes/{id do B}", "PACIENTE", "GET", 403),
                Arguments.of("PACIENTE A, PUT /pacientes/{id do B}", "PACIENTE", "PUT", 403),
                Arguments.of("PACIENTE A, DELETE /pacientes/{id do B}", "PACIENTE", "DELETE", 403),
                Arguments.of("MEDICO, GET /pacientes", "MEDICO", "LISTA", 403),
                Arguments.of("MEDICO, GET /pacientes/{id do B}", "MEDICO", "GET", 403),
                Arguments.of("sem token, GET /pacientes", "SEM_TOKEN", "LISTA", 401));
    }
}
