package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.e2e.Cadastros.MedicoComUsuario;
import io.restassured.response.Response;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Spec 002: ler e listar consultas (E2E-002-10 a 17 e 19). */
class ConsultaLeituraE2E {

    private final Keycloak.Usuario admin = Keycloak.admin();

    private static String medicoNovoId() {
        return Cadastros.medico(Cadastros.especialidade("Cardiologia")).id();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos10")
    @Tag("E2E-002-10")
    @DisplayName("E2E-002-10 Quem pode ler uma consulta")
    void quemPodeLerUmaConsulta(String leitor, int status) {
        Cadastros.Paciente p = Cadastros.paciente();
        MedicoComUsuario m = Cadastros.medicoComUsuario();
        String id = Consultas.agendar(p.usuario(), m.medico().id(), Horarios.daquiA(48));
        Verifica.status(Api.como(p.usuario()).get("/consultas/" + id), 200, "GET /consultas/{id} do dono (aquece o cache)");
        Keycloak.Usuario quem = switch (leitor) {
            case "o paciente P" -> p.usuario();
            case "outro paciente Q" -> Cadastros.paciente().usuario();
            case "o usuário do médico M" -> m.usuario();
            case "outro usuário MEDICO, de outro médico" -> Cadastros.medicoComUsuario().usuario();
            default -> admin;
        };

        Response r = Api.como(quem).get("/consultas/" + id);

        Verifica.status(r, status, "GET /consultas/{id} como " + leitor);
        if (status == 200) {
            Verifica.campo(r, "id", id, "GET /consultas/{id} como " + leitor);
        }
    }

    static Stream<Arguments> casos10() {
        return Stream.of(
                Arguments.of("o paciente P", 200),
                Arguments.of("outro paciente Q", 404),
                Arguments.of("o usuário do médico M", 200),
                Arguments.of("outro usuário MEDICO, de outro médico", 404),
                Arguments.of("o ADMIN", 200));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos11")
    @Tag("E2E-002-11")
    @DisplayName("E2E-002-11 Consulta inexistente, id inválido ou sem token")
    void consultaInexistenteOuSemToken(String nomeDoCaso, String ator, String id, int status) {
        if (status != 400) {
            // prova que a rota existe: uma consulta real é lida com 200, então o 404 e o 401 abaixo vêm da regra
            Cadastros.Paciente p = Cadastros.paciente();
            Consultas.agendar(p.usuario(), medicoNovoId(), Horarios.daquiA(48));
        }
        Keycloak.Usuario usuario = "PACIENTE".equals(ator) ? Cadastros.paciente().usuario() : Cadastros.ator(ator);

        Response r = Api.como(usuario).get("/consultas/" + ("uuid".equals(id) ? Dados.uuid() : id));

        Verifica.status(r, status, "GET /consultas/" + id + " como " + ator);
    }

    static Stream<Arguments> casos11() {
        return Stream.of(
                Arguments.of("paciente, uuid que nunca existiu", "PACIENTE", "uuid", 404),
                Arguments.of("ADMIN, uuid que nunca existiu", "ADMIN", "uuid", 404),
                Arguments.of("paciente, não-é-uuid", "PACIENTE", "não-é-uuid", 400),
                Arguments.of("ADMIN, não-é-uuid", "ADMIN", "não-é-uuid", 400),
                Arguments.of("sem token", "SEM_TOKEN", "uuid", 401));
    }

    @Test
    @Tag("E2E-002-12")
    @DisplayName("E2E-002-12 Paciente lista só as próprias consultas, ordenadas por início, com todos os status")
    void pacienteListaSoAsProprias() {
        Cadastros.Paciente p = Cadastros.paciente();
        Cadastros.Paciente q = Cadastros.paciente();
        String medico = medicoNovoId();
        ZonedDateTime dia = Horarios.diaExclusivo();
        String rejeitada = Consultas.solicitar(p.usuario(), Dados.uuid(), Horarios.as(dia, 9, 0));
        Consultas.aguardar(p.usuario(), rejeitada);
        String agendada = Consultas.agendar(p.usuario(), medico, Horarios.as(dia, 11, 0));
        Consultas.agendar(q.usuario(), medico, Horarios.as(dia, 10, 0));

        Response r = Consultas.listarDia(p.usuario(), dia);

        assertEquals(List.of(rejeitada, agendada), Consultas.ids(r),
                "A listagem de P deveria ter só a REJEITADA (09:00) e a AGENDADA (11:00), nessa ordem");
        assertEquals(List.of("REJEITADA", "AGENDADA"), r.<List<String>>path("content.status"),
                "Os status deveriam ser REJEITADA e AGENDADA");
    }

    @Test
    @Tag("E2E-002-13")
    @DisplayName("E2E-002-13 Filtros de e ate: de inclusivo, ate exclusivo, ambos opcionais")
    void filtrosDeEAte() {
        Cadastros.Paciente p = Cadastros.paciente();
        String medico = medicoNovoId();
        ZonedDateTime dia = Horarios.diaExclusivo();
        ZonedDateTime s1 = Horarios.as(dia, 9, 0);
        ZonedDateTime s2 = Horarios.as(dia, 10, 0);
        ZonedDateTime s3 = Horarios.as(dia, 11, 0);
        String i1 = Consultas.agendar(p.usuario(), medico, s1);
        String i2 = Consultas.agendar(p.usuario(), medico, s2);
        String i3 = Consultas.agendar(p.usuario(), medico, s3);

        assertEquals(List.of(i1, i2),
                Consultas.ids(Consultas.listar(p.usuario(), Map.of("de", Horarios.query(s1), "ate", Horarios.query(s3)))),
                "de=S1 e ate=S3 deveria listar S1 e S2");
        assertEquals(List.of(i1), Consultas.ids(Consultas.listar(p.usuario(), Map.of("ate", Horarios.query(s2)))),
                "só ate=S2 deveria listar S1");
        assertEquals(List.of(i2, i3), Consultas.ids(Consultas.listar(p.usuario(), Map.of("de", Horarios.query(s2)))),
                "só de=S2 deveria listar S2 e S3");
        assertEquals(List.of(i1, i2, i3), Consultas.ids(Consultas.listar(p.usuario(), Map.of())),
                "sem de nem ate deveria listar S1, S2 e S3");
    }

    @Test
    @Tag("E2E-002-14")
    @DisplayName("E2E-002-14 A listagem é paginada")
    void listagemPaginada() {
        Cadastros.Paciente p = Cadastros.paciente();
        String medico = medicoNovoId();
        ZonedDateTime dia = Horarios.diaExclusivo();
        Consultas.agendar(p.usuario(), medico, Horarios.as(dia, 9, 0));
        Consultas.agendar(p.usuario(), medico, Horarios.as(dia, 10, 0));
        String ultima = Consultas.agendar(p.usuario(), medico, Horarios.as(dia, 11, 0));

        Response pagina0 = Consultas.listar(p.usuario(), Map.of("page", 0, "size", 2));
        assertEquals(2, Consultas.ids(pagina0).size(), "A página 0 deveria ter 2 itens");
        Verifica.campo(pagina0, "page", 0, "página 0");
        Verifica.campo(pagina0, "size", 2, "página 0");
        Verifica.campo(pagina0, "totalElements", 3, "página 0");
        Verifica.campo(pagina0, "totalPages", 2, "página 0");

        Response pagina1 = Consultas.listar(p.usuario(), Map.of("page", 1, "size", 2));
        assertEquals(List.of(ultima), Consultas.ids(pagina1), "A página 1 deveria ter só a consulta de maior início");
        Verifica.campo(pagina1, "page", 1, "página 1");
    }

    @Test
    @Tag("E2E-002-15")
    @DisplayName("E2E-002-15 Médico lista só a própria agenda")
    void medicoListaSoAPropriaAgenda() {
        MedicoComUsuario m1 = Cadastros.medicoComUsuario();
        MedicoComUsuario m2 = Cadastros.medicoComUsuario();
        Cadastros.Paciente p1 = Cadastros.paciente();
        Cadastros.Paciente p2 = Cadastros.paciente();
        Cadastros.Paciente p3 = Cadastros.paciente();
        ZonedDateTime dia = Horarios.diaExclusivo();
        ZonedDateTime inicio = Horarios.as(dia, 10, 0);
        String agendadaM1 = Consultas.agendar(p1.usuario(), m1.medico().id(), inicio);
        Consultas.agendar(p2.usuario(), m2.medico().id(), inicio);
        Response rej = Consultas.processar(p3.usuario(), m1.medico().id(), inicio);
        Consultas.confere(rej, "REJEITADA", "MEDICO_OCUPADO", "Pré-condição: consulta de P3 com M1");

        Response r = Consultas.listarDia(m1.usuario(), dia);

        // As duas consultas têm o mesmo início, então a ordem entre elas não é definida pela spec.
        Set<String> esperado = Set.of(agendadaM1, rej.path("id"));
        assertEquals(esperado, new HashSet<>(Consultas.ids(r)),
                "A agenda de M1 deveria ter só a AGENDADA e a REJEITADA que citam M1");
        assertEquals(2, Consultas.ids(r).size(), "A agenda de M1 não deveria repetir itens");
    }

    @Test
    @Tag("E2E-002-16")
    @DisplayName("E2E-002-16 ADMIN lista as consultas de todos")
    void adminListaTodas() {
        Cadastros.Paciente p1 = Cadastros.paciente();
        Cadastros.Paciente p2 = Cadastros.paciente();
        ZonedDateTime dia = Horarios.diaExclusivo();
        String c1 = Consultas.agendar(p1.usuario(), medicoNovoId(), Horarios.as(dia, 9, 0));
        String c2 = Consultas.agendar(p2.usuario(), medicoNovoId(), Horarios.as(dia, 10, 0));

        Response r = Consultas.listarDia(admin, dia);

        assertEquals(List.of(c1, c2), Consultas.ids(r), "O ADMIN deveria ver exatamente as duas consultas, por início");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos17")
    @Tag("E2E-002-17")
    @DisplayName("E2E-002-17 Parâmetros inválidos ou ausência de token na listagem")
    void parametrosInvalidosNaListagem(String nomeDoCaso, String ator, Map<String, String> parametros, int status) {
        Keycloak.Usuario usuario;
        if ("SEM_TOKEN".equals(ator)) {
            // prova que a rota existe: um paciente consegue listar, então o 401 abaixo vem da regra
            Consultas.listar(Cadastros.paciente().usuario(), Map.of());
            usuario = null;
        } else {
            usuario = Cadastros.paciente().usuario();
        }
        ZonedDateTime t = ZonedDateTime.now(Horarios.SP).plusDays(30);
        Map<String, String> params = new java.util.LinkedHashMap<>();
        parametros.forEach((k, v) -> params.put(k, v.replace("<t>", Horarios.query(t))
                .replace("<t-1d>", Horarios.query(t.minusDays(1)))));

        Response r = Api.como(usuario).queryParams(params).get("/consultas");

        Verifica.status(r, status, "GET /consultas " + params);
    }

    static Stream<Arguments> casos17() {
        return Stream.of(
                Arguments.of("de=ontem", "PACIENTE", Map.of("de", "ontem"), 400),
                Arguments.of("ate=ontem", "PACIENTE", Map.of("ate", "ontem"), 400),
                Arguments.of("de depois de ate", "PACIENTE", Map.of("de", "<t>", "ate", "<t-1d>"), 400),
                Arguments.of("de igual a ate", "PACIENTE", Map.of("de", "<t>", "ate", "<t>"), 400),
                Arguments.of("size=0", "PACIENTE", Map.of("size", "0"), 400),
                Arguments.of("size=101", "PACIENTE", Map.of("size", "101"), 400),
                Arguments.of("page=-1", "PACIENTE", Map.of("page", "-1"), 400),
                Arguments.of("size=abc", "PACIENTE", Map.of("size", "abc"), 400),
                Arguments.of("sem token", "SEM_TOKEN", Map.of(), 401));
    }

    @Test
    @Tag("E2E-002-19")
    @DisplayName("E2E-002-19 Usuário MEDICO sem cadastro de médico recebe lista vazia")
    void medicoSemCadastroRecebeListaVazia() {
        Keycloak.Usuario semCadastro = Keycloak.criarUsuario("MEDICO");
        ZonedDateTime dia = Horarios.diaExclusivo();
        Consultas.agendar(Cadastros.paciente().usuario(), medicoNovoId(), Horarios.as(dia, 10, 0));

        Response r = Consultas.listarDia(semCadastro, dia);

        assertTrue(Consultas.ids(r).isEmpty(), "A lista deveria vir vazia, mas veio " + Consultas.ids(r));
        Verifica.campo(r, "totalElements", 0, "GET /consultas de MEDICO sem cadastro");
    }
}
