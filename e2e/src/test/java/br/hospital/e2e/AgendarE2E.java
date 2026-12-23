package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.e2e.Cadastros.Medico;
import io.restassured.response.Response;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 002: agendar (E2E-002-01 a 09 e 18). */
class AgendarE2E {

    private final Keycloak.Usuario admin = Keycloak.admin();

    private static Medico medicoNovo() {
        return Cadastros.medico(Cadastros.especialidade("Cardiologia"));
    }

    private static Map<String, Object> pedido(String medicoId, String inicio) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("medicoId", medicoId);
        corpo.put("inicio", inicio);
        return corpo;
    }

    @ParameterizedTest(name = "início terminando em {0}")
    @ValueSource(ints = {0, 30})
    @Tag("E2E-002-01")
    @DisplayName("E2E-002-01 Paciente agenda uma consulta e ela fica AGENDADA")
    void pacienteAgendaEFicaAgendada(int minuto) {
        Cadastros.Paciente paciente = Cadastros.paciente();
        Medico medico = medicoNovo();
        ZonedDateTime inicio = Horarios.primeiroDepois(ZonedDateTime.now(Horarios.SP).plusHours(48), minuto);

        String id = Consultas.solicitar(paciente.usuario(), medico.id(), inicio);

        Response r = Consultas.aguardar(paciente.usuario(), id);
        Verifica.campo(r, "id", id, "GET /consultas/{id}");
        Verifica.campo(r, "medicoId", medico.id(), "GET /consultas/{id}");
        Verifica.campo(r, "pacienteId", paciente.id(), "GET /consultas/{id}");
        Horarios.mesmoInstante(r.path("inicio"), inicio, "GET /consultas/{id}");
        Consultas.confere(r, "AGENDADA", null, "GET /consultas/{id}");
    }

    @ParameterizedTest(name = "offset {0}")
    @ValueSource(strings = {"-03:00", "Z", "+09:45"})
    @Tag("E2E-002-02")
    @DisplayName("E2E-002-02 O horário é avaliado no fuso America/Sao_Paulo, qualquer que seja o offset enviado")
    void horarioAvaliadoNoFusoDeSaoPaulo(String offset) {
        Cadastros.Paciente paciente = Cadastros.paciente();
        Medico medico = medicoNovo();
        ZonedDateTime inicio = Horarios.as(Horarios.diaExclusivo(), 14, 30);
        String texto = Horarios.iso(inicio, ZoneOffset.of(offset));

        String id = Consultas.solicitar(paciente.usuario(), medico.id(), texto);

        Response r = Consultas.aguardar(paciente.usuario(), id);
        Consultas.confere(r, "AGENDADA", null, "GET /consultas/{id} (pedido com " + texto + ")");
        Horarios.mesmoInstante(r.path("inicio"), inicio, "GET /consultas/{id}");
    }

    @Test
    @Tag("E2E-002-03")
    @DisplayName("E2E-002-03 O mesmo médico atende horários consecutivos")
    void medicoAtendeHorariosConsecutivos() {
        Cadastros.Paciente p1 = Cadastros.paciente();
        Cadastros.Paciente p2 = Cadastros.paciente();
        Medico medico = medicoNovo();
        ZonedDateTime dia = Horarios.diaExclusivo();

        String id1 = Consultas.solicitar(p1.usuario(), medico.id(), Horarios.as(dia, 10, 0));
        String id2 = Consultas.solicitar(p2.usuario(), medico.id(), Horarios.as(dia, 10, 30));

        Consultas.confere(Consultas.aguardar(p1.usuario(), id1), "AGENDADA", null, "consulta das 10:00");
        Consultas.confere(Consultas.aguardar(p2.usuario(), id2), "AGENDADA", null, "consulta das 10:30");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos04")
    @Tag("E2E-002-04")
    @DisplayName("E2E-002-04 Pedido que viola uma regra de domínio é aceito (202) e depois fica REJEITADA com o motivo")
    void pedidoQueViolaRegraFicaRejeitada(String nomeDoCaso, String situacao, String motivo) {
        Keycloak.Usuario usuario;
        String pacienteId = null;
        String medicoId = medicoNovo().id();
        ZonedDateTime inicio = Horarios.daquiA(48);
        String texto = Horarios.iso(inicio);
        switch (situacao) {
            case "minuto15" -> texto = Horarios.iso(inicio.withMinute(15));
            case "minuto45" -> texto = Horarios.iso(inicio.withMinute(45));
            case "segundos" -> texto = Horarios.iso(inicio.withMinute(30).withSecond(15));
            case "passado" -> texto = Horarios.iso(ZonedDateTime.now(Horarios.SP).minusDays(1).withHour(10)
                    .withMinute(0).withSecond(0).withNano(0));
            default -> { }
        }
        switch (situacao) {
            case "sem cadastro" -> usuario = Cadastros.usuarioPaciente();
            case "cadastro excluído" -> {
                usuario = Cadastros.paciente().usuario();
                Verifica.status(Api.como(usuario).delete("/pacientes/me"), 204, "Pré-condição: DELETE /pacientes/me");
            }
            default -> {
                Cadastros.Paciente p = Cadastros.paciente();
                usuario = p.usuario();
                pacienteId = p.id();
            }
        }
        if ("médico inexistente".equals(situacao)) {
            medicoId = Dados.uuid();
        } else if ("médico excluído".equals(situacao)) {
            Cadastros.excluirMedico(medicoId);
        }

        String id = Consultas.solicitar(usuario, medicoId, texto);

        Response r = Consultas.aguardar(usuario, id);
        Consultas.confere(r, "REJEITADA", motivo, "GET /consultas/{id} (" + nomeDoCaso + ")");
        Verifica.campo(r, "pacienteId", pacienteId, "GET /consultas/{id} (" + nomeDoCaso + ")");
    }

    static Stream<Arguments> casos04() {
        return Stream.of(
                Arguments.of("início em :15", "minuto15", "SLOT_INVALIDO"),
                Arguments.of("início em :45", "minuto45", "SLOT_INVALIDO"),
                Arguments.of("início em :30:15 (com segundos)", "segundos", "SLOT_INVALIDO"),
                Arguments.of("início ontem às 10:00", "passado", "DATA_NO_PASSADO"),
                Arguments.of("usuário sem cadastro", "sem cadastro", "PACIENTE_NAO_CADASTRADO"),
                Arguments.of("cadastro excluído", "cadastro excluído", "PACIENTE_NAO_CADASTRADO"),
                Arguments.of("médico que nunca existiu", "médico inexistente", "MEDICO_NAO_ENCONTRADO"),
                Arguments.of("médico excluído", "médico excluído", "MEDICO_INATIVO"));
    }

    @Test
    @Tag("E2E-002-05")
    @DisplayName("E2E-002-05 Médico já ocupado no horário rejeita o segundo paciente")
    void medicoOcupadoRejeitaSegundoPaciente() {
        Cadastros.Paciente p1 = Cadastros.paciente();
        Cadastros.Paciente p2 = Cadastros.paciente();
        Medico medico = medicoNovo();
        ZonedDateTime inicio = Horarios.daquiA(48);
        String primeira = Consultas.agendar(p1.usuario(), medico.id(), inicio);

        Response segunda = Consultas.processar(p2.usuario(), medico.id(), inicio);

        Consultas.confere(segunda, "REJEITADA", "MEDICO_OCUPADO", "consulta do segundo paciente");
        Consultas.confere(Consultas.aguardar(p1.usuario(), primeira), "AGENDADA", null, "consulta do primeiro paciente");
    }

    @Test
    @Tag("E2E-002-06")
    @DisplayName("E2E-002-06 Paciente já ocupado no horário é rejeitado, e a rejeição não ocupa o horário do outro médico")
    void pacienteOcupadoERejeicaoNaoOcupaHorario() {
        Cadastros.Paciente p = Cadastros.paciente();
        Cadastros.Paciente q = Cadastros.paciente();
        Medico a = medicoNovo();
        Medico b = medicoNovo();
        ZonedDateTime inicio = Horarios.daquiA(48);
        Consultas.agendar(p.usuario(), a.id(), inicio);

        Response pComB = Consultas.processar(p.usuario(), b.id(), inicio);
        Consultas.confere(pComB, "REJEITADA", "PACIENTE_OCUPADO", "consulta de P com B");

        Response qComB = Consultas.processar(q.usuario(), b.id(), inicio);
        Consultas.confere(qComB, "AGENDADA", null, "consulta de Q com B no horário da rejeição de P");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos07")
    @Tag("E2E-002-07")
    @DisplayName("E2E-002-07 Com várias violações, vale o primeiro motivo da ordem de precedência")
    void primeiroMotivoDaPrecedencia(String violacoes, String motivo) {
        ZonedDateTime futuro = Horarios.daquiA(48);
        ZonedDateTime ontem = ZonedDateTime.now(Horarios.SP).minusDays(1).withHour(10).withSecond(0).withNano(0);
        Keycloak.Usuario usuario;
        String medicoId;
        String texto;
        switch (violacoes) {
            case "slot e passado" -> {
                usuario = Cadastros.paciente().usuario();
                medicoId = medicoNovo().id();
                ZonedDateTime inicio = ontem.withMinute(15);
                assertTrue(inicio.isBefore(ZonedDateTime.now(Horarios.SP)) && inicio.getMinute() == 15,
                        "O pedido deveria estar no passado e fora de :00/:30");
                texto = Horarios.iso(inicio);
            }
            case "passado e sem cadastro" -> {
                usuario = Cadastros.usuarioPaciente();
                Verifica.status(Api.como(usuario).get("/pacientes/me"), 404, "Guarda: o usuário não pode ter cadastro");
                medicoId = medicoNovo().id();
                texto = Horarios.iso(ontem.withMinute(0));
            }
            case "sem cadastro e médico inexistente" -> {
                usuario = Cadastros.usuarioPaciente();
                Verifica.status(Api.como(usuario).get("/pacientes/me"), 404, "Guarda: o usuário não pode ter cadastro");
                medicoId = Dados.uuid();
                Verifica.status(Api.como(admin).get("/medicos/" + medicoId), 404, "Guarda: o médico não pode existir");
                texto = Horarios.iso(futuro);
            }
            default -> {
                Cadastros.Paciente p = Cadastros.paciente();
                Cadastros.Paciente q = Cadastros.paciente();
                Medico m = medicoNovo();
                Medico outro = medicoNovo();
                usuario = p.usuario();
                medicoId = m.id();
                Consultas.agendar(q.usuario(), m.id(), futuro); // médico ocupado
                Consultas.agendar(p.usuario(), outro.id(), futuro); // paciente ocupado
                texto = Horarios.iso(futuro);
            }
        }

        String id = Consultas.solicitar(usuario, medicoId, texto);

        Consultas.confere(Consultas.aguardar(usuario, id), "REJEITADA", motivo, "GET /consultas/{id} (" + violacoes + ")");
    }

    static Stream<Arguments> casos07() {
        return Stream.of(
                Arguments.of("slot e passado", "SLOT_INVALIDO"),
                Arguments.of("passado e sem cadastro", "DATA_NO_PASSADO"),
                Arguments.of("sem cadastro e médico inexistente", "PACIENTE_NAO_CADASTRADO"),
                Arguments.of("médico ocupado e paciente ocupado", "MEDICO_OCUPADO"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos08")
    @Tag("E2E-002-08")
    @DisplayName("E2E-002-08 Forma inválida do pedido é recusada na hora pelo gateway")
    void formaInvalidaERecusadaPeloGateway(String nomeDoCaso, String corpo) {
        Keycloak.Usuario paciente = Cadastros.paciente().usuario();
        ZonedDateTime inicio = Horarios.daquiA(48);
        String json = corpo.replace("<uuid>", Dados.uuid()).replace("<horario>", Horarios.iso(inicio))
                .replace("<sem-offset>", inicio.toLocalDateTime().withNano(0).toString() + ":00");

        Response r = Api.como(paciente).body(json).post("/consultas");

        Verifica.status(r, 400, "POST /consultas com o corpo \"" + json + "\"");
    }

    static Stream<Arguments> casos08() {
        return Stream.of(
                Arguments.of("sem medicoId", "{\"inicio\": \"<horario>\"}"),
                Arguments.of("sem inicio", "{\"medicoId\": \"<uuid>\"}"),
                Arguments.of("medicoId não-é-uuid", "{\"medicoId\": \"não-é-uuid\", \"inicio\": \"<horario>\"}"),
                Arguments.of("inicio que não é data", "{\"medicoId\": \"<uuid>\", \"inicio\": \"amanhã às 10\"}"),
                Arguments.of("campo desconhecido", "{\"medicoId\": \"<uuid>\", \"inicio\": \"<horario>\", \"extra\": 1}"),
                Arguments.of("JSON malformado", "{\"medicoId\": \"<uuid>\", \"inicio\": \"<horario>\""),
                Arguments.of("inicio sem offset", "{\"medicoId\": \"<uuid>\", \"inicio\": \"<sem-offset>\"}"),
                Arguments.of("corpo vazio", ""));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "MEDICO", "SEM_TOKEN"})
    @Tag("E2E-002-09")
    @DisplayName("E2E-002-09 Só o PACIENTE agenda")
    void soOPacienteAgenda(String ator) {
        Medico medico = medicoNovo();
        if ("SEM_TOKEN".equals(ator)) {
            // prova que a rota existe: um paciente consegue agendar, então o 401 abaixo vem da regra
            Consultas.solicitar(Cadastros.paciente().usuario(), medico.id(), Horarios.daquiA(48));
        }
        Keycloak.Usuario usuario = Cadastros.ator(ator);

        Response r = Api.como(usuario).body(pedido(medico.id(), Horarios.iso(Horarios.daquiA(72)))).post("/consultas");

        Verifica.status(r, "SEM_TOKEN".equals(ator) ? 401 : 403, "POST /consultas como " + ator);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"DELETE /medicos/{id de M}", "DELETE /pacientes/me (P)", "DELETE /pacientes/{id de P}"})
    @Tag("E2E-002-18")
    @DisplayName("E2E-002-18 Não se exclui médico nem paciente com consulta AGENDADA futura")
    void naoExcluiComConsultaAgendadaFutura(String operacao) {
        Cadastros.Paciente p = Cadastros.paciente();
        Medico m = medicoNovo();
        String consulta = Consultas.agendar(p.usuario(), m.id(), Horarios.daquiA(48));

        Response r = switch (operacao) {
            case "DELETE /medicos/{id de M}" -> Api.como(admin).delete("/medicos/" + m.id());
            case "DELETE /pacientes/me (P)" -> Api.como(p.usuario()).delete("/pacientes/me");
            default -> Api.como(admin).delete("/pacientes/" + p.id());
        };

        Verifica.status(r, 409, operacao);
        Consultas.confere(Consultas.aguardar(p.usuario(), consulta), "AGENDADA", null, "consulta após o DELETE recusado");
        Verifica.status(Api.como(admin).get("/medicos/" + m.id()), 200, "GET /medicos/{id} após o DELETE recusado");
        Verifica.status(Api.como(p.usuario()).get("/pacientes/me"), 200, "GET /pacientes/me após o DELETE recusado");
    }
}
