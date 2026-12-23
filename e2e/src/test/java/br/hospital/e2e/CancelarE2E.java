package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import br.hospital.e2e.Cadastros.Medico;
import br.hospital.e2e.Cadastros.Paciente;
import io.restassured.response.Response;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Spec 003: cancelar (E2E-003-01 a 11). */
class CancelarE2E {

    private final Keycloak.Usuario admin = Keycloak.admin();

    /** Consulta AGENDADA já processada, de um paciente novo com um médico novo. */
    private record Agendada(Paciente paciente, Medico medico, String id, ZonedDateTime inicio) {
    }

    private static Medico medicoNovo() {
        return Cadastros.medico(Cadastros.especialidade("Cardiologia"));
    }

    private static Agendada agendada(int horas) {
        return agendada(Cadastros.paciente(), horas);
    }

    private static Agendada agendada(Paciente p, int horas) {
        Medico m = medicoNovo();
        ZonedDateTime inicio = Horarios.daquiA(horas);
        return new Agendada(p, m, Consultas.agendar(p.usuario(), m.id(), inicio), inicio);
    }

    private Response cancelarOk(Keycloak.Usuario quem, String id, String acao) {
        return Verifica.status(Consultas.cancelar(quem, id), 200, acao);
    }

    /** Prova que o endpoint existe: o paciente cancela com 200 uma consulta sua. */
    private static void provarRotaComoPaciente(Paciente p) {
        Agendada a = agendada(p, 48);
        Verifica.status(Consultas.cancelar(p.usuario(), a.id()), 200, "Pré-condição: o paciente cancela a própria consulta");
    }

    /** Prova que o endpoint existe: o ADMIN cancela com 200 a consulta de um paciente. */
    private void provarRotaComoAdmin() {
        Verifica.status(Consultas.cancelar(admin, agendada(48).id()), 200, "Pré-condição: o ADMIN cancela uma consulta");
    }

    private static void statusDaConsulta(Keycloak.Usuario dono, String id, String esperado, String acao) {
        Response r = Verifica.status(Api.como(dono).get("/consultas/" + id), 200, "GET /consultas/{id} " + acao);
        Verifica.campo(r, "status", esperado, "GET /consultas/{id} " + acao);
    }

    private static Response listarHorario(Keycloak.Usuario usuario, ZonedDateTime inicio) {
        return Consultas.listar(usuario,
                Map.of("de", Horarios.query(inicio), "ate", Horarios.query(inicio.plusMinutes(30))));
    }

    @Test
    @Tag("E2E-003-01")
    @DisplayName("E2E-003-01 Paciente cancela a própria consulta com antecedência")
    void pacienteCancelaAPropriaConsulta() {
        Agendada a = agendada(48);
        Verifica.status(Api.como(a.paciente().usuario()).get("/consultas/" + a.id()), 200, "GET /consultas/{id} (aquece o cache)");

        Response r = cancelarOk(a.paciente().usuario(), a.id(), "POST /consultas/{id}/cancelar");

        Consultas.confere(r, "CANCELADA", null, "POST /consultas/{id}/cancelar");
        Response lida = Verifica.status(Api.como(a.paciente().usuario()).get("/consultas/" + a.id()), 200,
                "GET /consultas/{id} após cancelar");
        assertEquals(lida.jsonPath().getMap("$"), r.jsonPath().getMap("$"),
                "O corpo do cancelamento deveria ser igual ao de GET /consultas/{id}");
        Consultas.confere(lida, "CANCELADA", null, "GET /consultas/{id} após cancelar");
        assertEquals(List.of("CANCELADA"), listarHorario(a.paciente().usuario(), a.inicio()).<List<String>>path("content.status"),
                "A listagem de P deveria mostrar a consulta como CANCELADA");
    }

    @ParameterizedTest(name = "daqui a {0}h")
    @MethodSource("casos02")
    @Tag("E2E-003-02")
    @DisplayName("E2E-003-02 O PACIENTE só cancela com 24h ou mais de antecedência")
    void pacienteExige24h(int horas, int status, String situacao) {
        Agendada a = agendada(horas);

        Response r = Consultas.cancelar(a.paciente().usuario(), a.id());

        Verifica.status(r, status, "POST /consultas/{id}/cancelar de consulta daqui a " + horas + "h");
        statusDaConsulta(a.paciente().usuario(), a.id(), situacao, "após o cancelamento");
    }

    static Stream<Arguments> casos02() {
        return Stream.of(
                Arguments.of(3, 422, "AGENDADA"),
                Arguments.of(23, 422, "AGENDADA"),
                Arguments.of(25, 200, "CANCELADA"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos03")
    @Tag("E2E-003-03")
    @DisplayName("E2E-003-03 Cancelar libera o horário do médico e do paciente")
    void cancelarLiberaOHorario(String nomeDoCaso, String cancelador, int horas, String quem) {
        Paciente p = Cadastros.paciente();
        Medico a = medicoNovo();
        ZonedDateTime inicio = Horarios.daquiA(horas);
        String id = Consultas.agendar(p.usuario(), a.id(), inicio);
        cancelarOk("P".equals(cancelador) ? p.usuario() : admin, id, "POST /consultas/{id}/cancelar");

        Response nova;
        if ("Q".equals(quem)) {
            nova = Consultas.processar(Cadastros.paciente().usuario(), a.id(), inicio);
        } else {
            nova = Consultas.processar(p.usuario(), medicoNovo().id(), inicio);
        }

        Consultas.confere(nova, "AGENDADA", null, "nova consulta no horário liberado");
    }

    static Stream<Arguments> casos03() {
        return Stream.of(
                Arguments.of("P cancela, Q agenda com o médico A", "P", 48, "Q"),
                Arguments.of("P cancela, o próprio P agenda com outro médico", "P", 48, "P"),
                Arguments.of("ADMIN cancela, Q agenda com o médico A", "ADMIN", 3, "Q"),
                Arguments.of("ADMIN cancela, o próprio P agenda com outro médico", "ADMIN", 3, "P"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos04")
    @Tag("E2E-003-04")
    @DisplayName("E2E-003-04 Consulta inexistente ou, para o paciente, de outro paciente dá 404, sem revelar que existe")
    void consultaInexistenteOuAlheiaDa404(String nomeDoCaso, String ator, String consulta) {
        Keycloak.Usuario quem;
        if ("ADMIN".equals(ator)) {
            provarRotaComoAdmin();
            quem = admin;
        } else {
            Paciente intruso = Cadastros.paciente();
            provarRotaComoPaciente(intruso);
            quem = intruso.usuario();
        }
        String id;
        Keycloak.Usuario dono = null;
        String statusAntes = null;
        if ("inexistente".equals(consulta)) {
            id = Dados.uuid();
        } else {
            Paciente p = Cadastros.paciente();
            dono = p.usuario();
            if ("rejeitada".equals(consulta)) {
                id = Consultas.solicitar(p.usuario(), Dados.uuid(), Horarios.daquiA(48));
                Consultas.aguardar(p.usuario(), id);
                statusAntes = "REJEITADA";
            } else {
                id = agendada(p, 48).id();
                statusAntes = "AGENDADA";
                if ("cancelada".equals(consulta)) {
                    cancelarOk(p.usuario(), id, "Pré-condição: o dono cancela a própria consulta");
                    statusAntes = "CANCELADA";
                }
            }
        }

        Response r = Consultas.cancelar(quem, id);

        Verifica.status(r, 404, "POST /consultas/{id}/cancelar (" + nomeDoCaso + ")");
        if (dono != null) {
            statusDaConsulta(dono, id, statusAntes, "do dono após a tentativa alheia");
        }
    }

    static Stream<Arguments> casos04() {
        return Stream.of(
                Arguments.of("paciente alheio, uuid que nunca existiu", "PACIENTE", "inexistente"),
                Arguments.of("paciente alheio, AGENDADA de outro", "PACIENTE", "agendada"),
                Arguments.of("paciente alheio, CANCELADA de outro", "PACIENTE", "cancelada"),
                Arguments.of("paciente alheio, REJEITADA de outro", "PACIENTE", "rejeitada"),
                Arguments.of("ADMIN, uuid que nunca existiu", "ADMIN", "inexistente"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos05")
    @Tag("E2E-003-05")
    @DisplayName("E2E-003-05 Só consulta AGENDADA pode ser cancelada")
    void soAgendadaPodeSerCancelada(String nomeDoCaso, String ator, String consulta, int horas, String status) {
        Paciente p = Cadastros.paciente();
        String id;
        if (consulta.startsWith("REJEITADA")) {
            ZonedDateTime inicio = Horarios.daquiA(horas);
            if (consulta.endsWith("MEDICO_OCUPADO")) {
                Medico m = medicoNovo();
                Consultas.agendar(Cadastros.paciente().usuario(), m.id(), inicio);
                id = Consultas.solicitar(p.usuario(), m.id(), inicio);
            } else {
                id = Consultas.solicitar(p.usuario(), Dados.uuid(), inicio);
            }
            Consultas.aguardar(p.usuario(), id);
        } else {
            id = agendada(p, horas).id();
            Keycloak.Usuario canceladoPor = consulta.contains("pelo ADMIN") ? admin : p.usuario();
            cancelarOk(canceladoPor, id, "Pré-condição: cancelar a consulta");
        }
        Keycloak.Usuario quem = "ADMIN".equals(ator) ? admin : p.usuario();

        Response r = Consultas.cancelar(quem, id);

        Verifica.status(r, 409, "POST /consultas/{id}/cancelar de consulta " + consulta);
        statusDaConsulta(p.usuario(), id, status, "após o cancelamento recusado");
    }

    static Stream<Arguments> casos05() {
        return Stream.of(
                Arguments.of("P, já CANCELADA por P", "P", "CANCELADA por P", 48, "CANCELADA"),
                Arguments.of("P, REJEITADA por MEDICO_OCUPADO", "P", "REJEITADA por MEDICO_OCUPADO", 48, "REJEITADA"),
                Arguments.of("P, REJEITADA por MEDICO_NAO_ENCONTRADO", "P", "REJEITADA por MEDICO_NAO_ENCONTRADO", 48, "REJEITADA"),
                Arguments.of("ADMIN, já CANCELADA pelo ADMIN", "ADMIN", "CANCELADA pelo ADMIN", 3, "CANCELADA"),
                Arguments.of("ADMIN, já CANCELADA por P", "ADMIN", "CANCELADA por P", 48, "CANCELADA"),
                Arguments.of("ADMIN, REJEITADA por MEDICO_NAO_ENCONTRADO", "ADMIN", "REJEITADA por MEDICO_NAO_ENCONTRADO", 48, "REJEITADA"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos06")
    @Tag("E2E-003-06")
    @DisplayName("E2E-003-06 Usuário MEDICO e quem não tem token não cancelam")
    void medicoESemTokenNaoCancelam(String ator, int status) {
        Cadastros.MedicoComUsuario m = Cadastros.medicoComUsuario();
        Paciente p = Cadastros.paciente();
        Agendada a = new Agendada(p, m.medico(), null, Horarios.daquiA(48));
        a = new Agendada(p, m.medico(), Consultas.agendar(p.usuario(), m.medico().id(), a.inicio()), a.inicio());
        if ("SEM_TOKEN".equals(ator)) {
            provarRotaComoPaciente(Cadastros.paciente());
        }
        Keycloak.Usuario quem = switch (ator) {
            case "MEDICO de M" -> m.usuario();
            case "SEM_TOKEN" -> null;
            default -> Cadastros.medicoComUsuario().usuario();
        };

        Response r = Consultas.cancelar(quem, a.id());

        Verifica.status(r, status, "POST /consultas/{id}/cancelar como " + ator);
        statusDaConsulta(a.paciente().usuario(), a.id(), "AGENDADA", "após a tentativa de " + ator);
    }

    static Stream<Arguments> casos06() {
        return Stream.of(
                Arguments.of("MEDICO de M", 403),
                Arguments.of("outro MEDICO", 403),
                Arguments.of("SEM_TOKEN", 401));
    }

    @Test
    @Tag("E2E-003-07")
    @DisplayName("E2E-003-07 Cancelar a única consulta futura libera a exclusão do médico e do paciente")
    void cancelarLiberaAExclusao() {
        Agendada a = agendada(48);
        Verifica.status(Api.como(admin).delete("/medicos/" + a.medico().id()), 409, "DELETE /medicos/{id} antes de cancelar");
        Verifica.status(Api.como(a.paciente().usuario()).delete("/pacientes/me"), 409, "DELETE /pacientes/me antes de cancelar");
        cancelarOk(a.paciente().usuario(), a.id(), "POST /consultas/{id}/cancelar");

        Verifica.status(Api.como(admin).delete("/medicos/" + a.medico().id()), 204, "DELETE /medicos/{id} após cancelar");
        Verifica.status(Api.como(a.paciente().usuario()).delete("/pacientes/me"), 204, "DELETE /pacientes/me após cancelar");
    }

    @Test
    @Tag("E2E-003-08")
    @DisplayName("E2E-003-08 O paciente continua dono das consultas de um cadastro excluído")
    void pacienteContinuaDonoAposRecadastro() {
        Agendada a = agendada(48);
        Keycloak.Usuario usuario = a.paciente().usuario();
        cancelarOk(usuario, a.id(), "POST /consultas/{id}/cancelar");
        Verifica.status(Api.como(usuario).delete("/pacientes/me"), 204, "DELETE /pacientes/me");
        Paciente novo = Cadastros.paciente(usuario, Cadastros.corpoPaciente());
        assertNotEquals(a.paciente().id(), novo.id(), "O recadastro deveria ter um id novo");

        statusDaConsulta(usuario, a.id(), "CANCELADA", "após o recadastro");

        assertEquals(List.of(a.id()), Consultas.ids(listarHorario(usuario, a.inicio())),
                "A listagem do paciente recadastrado deveria incluir a consulta");
        Verifica.status(Api.como(Cadastros.paciente().usuario()).get("/consultas/" + a.id()), 404,
                "GET /consultas/{id} por outro paciente");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos09")
    @Tag("E2E-003-09")
    @DisplayName("E2E-003-09 O papel é checado antes da existência da consulta, e o id deve ser UUID")
    void papelAntesDaExistencia(String nomeDoCaso, String ator, String id, int status) {
        Keycloak.Usuario quem;
        switch (ator) {
            case "ADMIN" -> {
                provarRotaComoAdmin();
                quem = admin;
            }
            case "PACIENTE" -> {
                Paciente p = Cadastros.paciente();
                provarRotaComoPaciente(p);
                quem = p.usuario();
            }
            default -> quem = Keycloak.criarUsuario("MEDICO");
        }

        Response r = Consultas.cancelar(quem, "uuid".equals(id) ? Dados.uuid() : id);

        Verifica.status(r, status, "POST /consultas/" + id + "/cancelar como " + ator);
    }

    static Stream<Arguments> casos09() {
        return Stream.of(
                Arguments.of("MEDICO, uuid que nunca existiu", "MEDICO", "uuid", 403),
                Arguments.of("ADMIN, uuid que nunca existiu", "ADMIN", "uuid", 404),
                Arguments.of("paciente, uuid que nunca existiu", "PACIENTE", "uuid", 404),
                Arguments.of("paciente, não-é-uuid", "PACIENTE", "não-é-uuid", 400),
                Arguments.of("ADMIN, não-é-uuid", "ADMIN", "não-é-uuid", 400));
    }

    @ParameterizedTest(name = "daqui a {0}h")
    @MethodSource("casos10")
    @Tag("E2E-003-10")
    @DisplayName("E2E-003-10 O ADMIN cancela a consulta de qualquer paciente, sem limite de antecedência")
    void adminCancelaSemLimite(int horas) {
        Agendada a = agendada(horas);
        Verifica.status(Api.como(a.paciente().usuario()).get("/consultas/" + a.id()), 200, "GET /consultas/{id} (aquece o cache)");

        Response r = cancelarOk(admin, a.id(), "POST /consultas/{id}/cancelar pelo ADMIN");

        Consultas.confere(r, "CANCELADA", null, "POST /consultas/{id}/cancelar pelo ADMIN");
        Response lida = Verifica.status(Api.como(a.paciente().usuario()).get("/consultas/" + a.id()), 200,
                "GET /consultas/{id} por P após o ADMIN cancelar");
        assertEquals(lida.jsonPath().getMap("$"), r.jsonPath().getMap("$"),
                "O corpo do cancelamento deveria ser igual ao de GET /consultas/{id}");
        Consultas.confere(lida, "CANCELADA", null, "GET /consultas/{id} por P após o ADMIN cancelar");
        assertEquals(List.of("CANCELADA"),
                listarHorario(a.paciente().usuario(), a.inicio()).<List<String>>path("content.status"),
                "A listagem de P deveria mostrar a consulta como CANCELADA");
    }

    static Stream<Arguments> casos10() {
        return Stream.of(Arguments.of(3), Arguments.of(23), Arguments.of(48));
    }

    @Test
    @Tag("E2E-003-11")
    @DisplayName("E2E-003-11 Consulta a menos de 24h presa a um médico: o ADMIN cancela e consegue excluí-lo")
    void adminLiberaOMedicoPresoPorConsultaProxima() {
        Agendada a = agendada(3);
        Verifica.status(Consultas.cancelar(a.paciente().usuario(), a.id()), 422, "P tenta cancelar a menos de 24h");
        Verifica.status(Api.como(admin).delete("/medicos/" + a.medico().id()), 409, "DELETE /medicos/{id} antes de cancelar");

        Response r = Consultas.cancelar(admin, a.id());

        Verifica.status(r, 200, "POST /consultas/{id}/cancelar pelo ADMIN");
        Verifica.campo(r, "status", "CANCELADA", "POST /consultas/{id}/cancelar pelo ADMIN");
        Verifica.status(Api.como(admin).delete("/medicos/" + a.medico().id()), 204, "DELETE /medicos/{id} após o ADMIN cancelar");
    }
}
