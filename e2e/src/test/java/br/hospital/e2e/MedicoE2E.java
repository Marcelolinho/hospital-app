package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.e2e.Cadastros.Especialidade;
import br.hospital.e2e.Cadastros.Medico;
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

/** Spec 001: médicos (E2E-001-11 a 20). */
class MedicoE2E {

    private static final Object AUSENTE = new Object();

    private final Keycloak.Usuario admin = Keycloak.admin();

    private Map<String, Object> corpoPut(String nome, String especialidadeId) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", nome);
        corpo.put("especialidadeId", especialidadeId);
        return corpo;
    }

    private Map<String, Object> obter(String id) {
        Response r = Verifica.status(Api.como(admin).get("/medicos/" + id), 200, "GET /medicos/" + id);
        return r.jsonPath().getMap("$");
    }

    @Test
    @Tag("E2E-001-11")
    @DisplayName("E2E-001-11 ADMIN cadastra um médico e qualquer papel o lê sem o keycloakUserId")
    void adminCadastraMedico() {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Map<String, Object> corpo = Cadastros.corpoMedico("Ana Souza " + Dados.token(), e);

        Response r = Verifica.status(Api.como(admin).body(corpo).post("/medicos"), 201, "POST /medicos");

        Verifica.temId(r, "POST /medicos");
        Verifica.campo(r, "nome", corpo.get("nome"), "POST /medicos");
        Verifica.campo(r, "crm", corpo.get("crm"), "POST /medicos");
        Verifica.campo(r, "especialidade.id", e.id(), "POST /medicos");
        Verifica.campo(r, "especialidade.nome", e.nome(), "POST /medicos");
        Verifica.campo(r, "keycloakUserId", corpo.get("keycloakUserId"), "POST /medicos");

        Response lido = Verifica.status(Api.como(Cadastros.ator("PACIENTE")).get("/medicos/" + r.path("id")), 200,
                "GET /medicos/{id} como PACIENTE");
        Verifica.campo(lido, "nome", corpo.get("nome"), "GET /medicos/{id}");
        Verifica.campo(lido, "crm", corpo.get("crm"), "GET /medicos/{id}");
        Verifica.campo(lido, "especialidade.id", e.id(), "GET /medicos/{id}");
        Verifica.campo(lido, "especialidade.nome", e.nome(), "GET /medicos/{id}");
        assertFalse(lido.jsonPath().getMap("$").containsKey("keycloakUserId"),
                "GET /medicos/{id} não deveria expor keycloakUserId: " + lido.asString());
    }

    @ParameterizedTest(name = "campo repetido: {0}")
    @ValueSource(strings = {"crm", "keycloakUserId"})
    @Tag("E2E-001-12")
    @DisplayName("E2E-001-12 Médico com CRM ou keycloakUserId já usado por médico ativo é recusado")
    void crmOuKeycloakUserIdDuplicado(String campo) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Medico existente = Cadastros.medico(e);
        Map<String, Object> corpo = Cadastros.corpoMedico("Outro " + Dados.token(), e);
        corpo.put(campo, "crm".equals(campo) ? existente.crm() : existente.keycloakUserId());

        Response r = Api.como(admin).body(corpo).post("/medicos");

        Verifica.status(r, 409, "POST /medicos repetindo " + campo);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos13")
    @Tag("E2E-001-13")
    @DisplayName("E2E-001-13 Dados inválidos no cadastro de médico dão 400")
    void dadosInvalidosNoCadastroDeMedico(String nomeDoCaso, String campo, Object valor) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Map<String, Object> corpo = Cadastros.corpoMedico("Ana Souza " + Dados.token(), e);
        if (valor == AUSENTE) {
            corpo.remove(campo);
        } else {
            corpo.put(campo, valor);
        }

        Response r = Api.como(admin).body(corpo).post("/medicos");

        Verifica.status(r, 400, "POST /medicos com " + nomeDoCaso + " e os demais campos válidos");
    }

    static Stream<Arguments> casos13() {
        return Stream.of(
                Arguments.of("crm 12345/SP", "crm", "12345/SP"),
                Arguments.of("crm 1234567/SP", "crm", "1234567/SP"),
                Arguments.of("crm 123456SP", "crm", "123456SP"),
                Arguments.of("crm ABCDEF/SP", "crm", "ABCDEF/SP"),
                Arguments.of("crm com UF inexistente", "crm", "123456/XX"),
                Arguments.of("crm com UF minúscula", "crm", "123456/sp"),
                Arguments.of("nome vazio", "nome", ""),
                Arguments.of("nome só espaços", "nome", "   "),
                Arguments.of("crm ausente", "crm", AUSENTE),
                Arguments.of("nome ausente", "nome", AUSENTE),
                Arguments.of("especialidadeId não-é-uuid", "especialidadeId", "não-é-uuid"),
                Arguments.of("keycloakUserId não-é-uuid", "keycloakUserId", "não-é-uuid"),
                Arguments.of("campo desconhecido", "extra", 1));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"POST", "PUT"})
    @Tag("E2E-001-14")
    @DisplayName("E2E-001-14 Especialidade inexistente no médico dá 422")
    void especialidadeInexistenteNoMedico(String metodo) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        String inexistente = Dados.uuid();

        Response r;
        if ("POST".equals(metodo)) {
            Map<String, Object> corpo = Cadastros.corpoMedico("Ana Souza " + Dados.token(), e);
            corpo.put("especialidadeId", inexistente);
            r = Api.como(admin).body(corpo).post("/medicos");
        } else {
            Medico m = Cadastros.medico(e);
            r = Api.como(admin).body(corpoPut(m.nome(), inexistente)).put("/medicos/" + m.id());
        }

        Verifica.status(r, 422, metodo + " /medicos com especialidadeId inexistente");
    }

    @Test
    @Tag("E2E-001-15")
    @DisplayName("E2E-001-15 ADMIN edita nome e especialidade do médico, e a lista reflete na hora")
    void adminEditaMedicoEListaReflete() {
        Especialidade a = Cadastros.especialidade("Cardiologia");
        Especialidade b = Cadastros.especialidade("Neurologia");
        Medico m = Cadastros.medico("Ana Souza " + Dados.token(), a);
        List<Map<String, Object>> aquecida = Api.lista(Verifica.status(
                Api.como(admin).get("/medicos?especialidadeId=" + a.id()), 200, "GET /medicos?especialidadeId=A"));
        Verifica.listaContem(aquecida, m.id(), "GET /medicos?especialidadeId=A antes do PUT");
        String novoNome = "Ana Lima " + Dados.token();

        Response r = Verifica.status(Api.como(admin).body(corpoPut(novoNome, b.id())).put("/medicos/" + m.id()), 200,
                "PUT /medicos/{id}");

        Verifica.campo(r, "nome", novoNome, "PUT /medicos/{id}");
        Verifica.campo(r, "especialidade.id", b.id(), "PUT /medicos/{id}");
        Verifica.campo(r, "crm", m.crm(), "PUT /medicos/{id}");
        Verifica.campo(r, "keycloakUserId", m.keycloakUserId(), "PUT /medicos/{id}");
        Verifica.listaNaoContem(Api.lista(Verifica.status(
                Api.como(admin).get("/medicos?especialidadeId=" + a.id()), 200, "GET /medicos?especialidadeId=A")),
                m.id(), "GET /medicos?especialidadeId=A após o PUT");
        Map<String, Object> naB = Api.porId(Api.lista(Verifica.status(
                Api.como(admin).get("/medicos?especialidadeId=" + b.id()), 200, "GET /medicos?especialidadeId=B")),
                m.id());
        assertEquals(novoNome, naB == null ? null : naB.get("nome"),
                "GET /medicos?especialidadeId=B deveria listar o médico com o nome novo");
        Response lido = Verifica.status(Api.como(admin).get("/medicos/" + m.id()), 200, "GET /medicos/{id}");
        Verifica.campo(lido, "nome", novoNome, "GET /medicos/{id}");
        Verifica.campo(lido, "especialidade.id", b.id(), "GET /medicos/{id}");
    }

    @ParameterizedTest(name = "campo {0}")
    @ValueSource(strings = {"crm", "keycloakUserId", "extra"})
    @Tag("E2E-001-16")
    @DisplayName("E2E-001-16 Campos imutáveis ou desconhecidos no PUT de médico dão 400")
    void camposImutaveisNoPutDeMedico(String campo) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Medico m = Cadastros.medico(e);
        Map<String, Object> corpo = corpoPut("Novo " + Dados.token(), e.id());
        corpo.put(campo, switch (campo) {
            case "crm" -> Dados.crm();
            case "keycloakUserId" -> Dados.uuid();
            default -> 1;
        });

        Response r = Api.como(admin).body(corpo).put("/medicos/" + m.id());

        Verifica.status(r, 400, "PUT /medicos/{id} com o campo " + campo);
        Map<String, Object> depois = obter(m.id());
        assertEquals(m.nome(), depois.get("nome"), "O médico deveria continuar com o nome original");
        assertEquals(m.crm(), depois.get("crm"), "O médico deveria continuar com o CRM original");
    }

    @Test
    @Tag("E2E-001-17")
    @DisplayName("E2E-001-17 Listar médicos por especialidade, ordenados por nome")
    void listarMedicosPorEspecialidadeOrdenados() {
        Especialidade a = Cadastros.especialidade("Cardiologia");
        Especialidade b = Cadastros.especialidade("Neurologia");
        Medico zeca = Cadastros.medico("Zeca " + Dados.token(), a);
        Medico ana = Cadastros.medico("Ana " + Dados.token(), a);
        Medico beto = Cadastros.medico("Beto " + Dados.token(), b);

        Response r = Verifica.status(Api.como(Cadastros.ator("PACIENTE")).get("/medicos?especialidadeId=" + a.id()),
                200, "GET /medicos?especialidadeId=A como PACIENTE");

        List<String> ids = Api.lista(r).stream().map(i -> (String) i.get("id")).toList();
        assertEquals(List.of(ana.id(), zeca.id()), ids,
                "A lista deveria ter exatamente Ana e Zeca, nessa ordem (Beto é de outra especialidade: " + beto.id() + ")");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos18")
    @Tag("E2E-001-18")
    @DisplayName("E2E-001-18 Médico inexistente ou excluído dá 404; id que não é UUID dá 400")
    void medicoInexistenteOuIdInvalido(String nomeDoCaso, String situacao, String operacao, int status) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        String id;
        switch (situacao) {
            case "excluído" -> {
                id = Cadastros.medico(e).id();
                Cadastros.excluirMedico(id);
            }
            case "não-é-uuid" -> id = "não-é-uuid";
            default -> {
                Cadastros.medico(e); // prova que a rota existe: o 404 abaixo vem da regra
                id = Dados.uuid();
            }
        }

        Response r = switch (operacao) {
            case "GET" -> Api.como(admin).get("/medicos/" + id);
            case "PUT" -> Api.como(admin).body(corpoPut("Novo " + Dados.token(), e.id())).put("/medicos/" + id);
            default -> Api.como(admin).delete("/medicos/" + id);
        };

        Verifica.status(r, status, operacao + " /medicos/" + id + " (" + situacao + ")");
    }

    static Stream<Arguments> casos18() {
        return Stream.of(
                Arguments.of("nunca existente, GET", "nunca existente", "GET", 404),
                Arguments.of("nunca existente, PUT", "nunca existente", "PUT", 404),
                Arguments.of("nunca existente, DELETE", "nunca existente", "DELETE", 404),
                Arguments.of("excluído, GET", "excluído", "GET", 404),
                Arguments.of("excluído, PUT", "excluído", "PUT", 404),
                Arguments.of("excluído, DELETE", "excluído", "DELETE", 404),
                Arguments.of("não-é-uuid, GET", "não-é-uuid", "GET", 400),
                Arguments.of("não-é-uuid, PUT", "não-é-uuid", "PUT", 400),
                Arguments.of("não-é-uuid, DELETE", "não-é-uuid", "DELETE", 400));
    }

    @Test
    @Tag("E2E-001-19")
    @DisplayName("E2E-001-19 Excluir médico o tira das leituras e libera CRM e keycloakUserId")
    void excluirMedicoLiberaCrmEKeycloakUserId() {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        String keycloakUserId = Keycloak.criarUsuario("MEDICO").sub();
        Map<String, Object> corpo = Cadastros.corpoMedico("Ana Souza " + Dados.token(), e);
        corpo.put("keycloakUserId", keycloakUserId);
        Medico m = Cadastros.medico(corpo, e);

        Verifica.status(Api.como(admin).delete("/medicos/" + m.id()), 204, "DELETE /medicos/{id}");

        Verifica.listaNaoContem(Api.lista(Verifica.status(
                Api.como(admin).get("/medicos?especialidadeId=" + e.id()), 200, "GET /medicos?especialidadeId=")),
                m.id(), "GET /medicos?especialidadeId= após excluir");
        Response novo = Verifica.status(Api.como(admin).body(corpo).post("/medicos"), 201,
                "POST /medicos com o mesmo crm e keycloakUserId do médico excluído");
        assertNotEquals(m.id(), novo.path("id"), "O recadastro deveria ter um id novo");
        assertTrue(Keycloak.usuarioExiste(keycloakUserId),
                "O usuário " + keycloakUserId + " deveria continuar existindo no Keycloak");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos20")
    @Tag("E2E-001-20")
    @DisplayName("E2E-001-20 Só o ADMIN escreve médicos")
    void soAdminEscreveMedicos(String nomeDoCaso, String ator, String operacao, int status) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Medico m = Cadastros.medico(e);
        Keycloak.Usuario usuario = Cadastros.ator(ator);

        Response r = switch (operacao) {
            case "POST" -> Api.como(usuario).body(Cadastros.corpoMedico("Novo " + Dados.token(), e)).post("/medicos");
            case "PUT" -> Api.como(usuario).body(corpoPut("Novo " + Dados.token(), e.id())).put("/medicos/" + m.id());
            case "DELETE" -> Api.como(usuario).delete("/medicos/" + m.id());
            default -> Api.como(usuario).get("/medicos/" + m.id());
        };

        Verifica.status(r, status, operacao + " /medicos como " + ator);
        Map<String, Object> depois = obter(m.id());
        assertEquals(m.nome(), depois.get("nome"), "O médico existente deveria continuar com o nome original");
        assertEquals(m.crm(), depois.get("crm"), "O médico existente deveria continuar com o CRM original");
    }

    static Stream<Arguments> casos20() {
        return Stream.of(
                Arguments.of("MEDICO POST", "MEDICO", "POST", 403),
                Arguments.of("MEDICO PUT", "MEDICO", "PUT", 403),
                Arguments.of("MEDICO DELETE", "MEDICO", "DELETE", 403),
                Arguments.of("PACIENTE POST", "PACIENTE", "POST", 403),
                Arguments.of("PACIENTE PUT", "PACIENTE", "PUT", 403),
                Arguments.of("PACIENTE DELETE", "PACIENTE", "DELETE", 403),
                Arguments.of("sem token GET", "SEM_TOKEN", "GET", 401),
                Arguments.of("sem token POST", "SEM_TOKEN", "POST", 401));
    }
}
