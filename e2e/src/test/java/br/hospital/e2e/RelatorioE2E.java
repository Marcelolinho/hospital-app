package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;

import br.hospital.e2e.Cadastros.Especialidade;
import br.hospital.e2e.Cadastros.Medico;
import br.hospital.e2e.Cadastros.Paciente;
import io.restassured.response.Response;
import java.time.ZonedDateTime;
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

/** Spec 005: relatórios (E2E-005-01 a 09). */
class RelatorioE2E {

    private final Keycloak.Usuario admin = Keycloak.admin();

    private static Medico medicoNovo() {
        return Cadastros.medico(Cadastros.especialidade("Cardiologia"));
    }

    private static ZonedDateTime hora(ZonedDateTime dia, int hora) {
        return Horarios.as(dia, hora, 0);
    }

    private static void cancelar(Paciente p, String consulta) {
        Verifica.status(Consultas.cancelar(p.usuario(), consulta), 200, "Pré-condição: cancelar a consulta");
    }

    private static List<Map<String, Object>> medicos(Response r) {
        return r.path("medicos");
    }

    @Test
    @Tag("E2E-005-01")
    @DisplayName("E2E-005-01 Consultas por status no período")
    void consultasPorStatus() {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Paciente p = Cadastros.paciente();
        Medico m = medicoNovo();
        Consultas.agendar(p.usuario(), m.id(), hora(dia, 9));
        Consultas.agendar(p.usuario(), m.id(), hora(dia, 10));
        Consultas.aguardar(p.usuario(), Consultas.solicitar(p.usuario(), Dados.uuid(), hora(dia, 11)));
        cancelar(p, Consultas.agendar(p.usuario(), m.id(), hora(dia, 12)));

        Response r = Relatorios.doAdmin("consultas-por-status", dia, dia.plusDays(1));

        assertEquals(Map.of("AGENDADA", 2, "REJEITADA", 1, "CANCELADA", 1), r.path("totais"),
                "Os totais por status do período do teste diferem do esperado");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"consultas-por-status", "consultas-por-medico"})
    @Tag("E2E-005-02")
    @DisplayName("E2E-005-02 Período sem consultas")
    void periodoSemConsultas(String relatorio) {
        ZonedDateTime dia = Horarios.diaExclusivo();

        Response r = Relatorios.doAdmin(relatorio, dia, dia.plusDays(1));

        if ("consultas-por-status".equals(relatorio)) {
            assertEquals(Map.of("AGENDADA", 0, "REJEITADA", 0, "CANCELADA", 0), r.path("totais"),
                    "Os três status deveriam aparecer com zero");
        } else {
            assertEquals(List.of(), medicos(r), "\"medicos\" deveria ser uma lista vazia");
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"consultas-por-status", "consultas-por-medico"})
    @Tag("E2E-005-03")
    @DisplayName("E2E-005-03 O período filtra pelo início da consulta, com de inclusivo e ate exclusivo")
    void periodoFiltraPeloInicio(String relatorio) {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Paciente p = Cadastros.paciente();
        Medico m = medicoNovo();
        for (int h = 9; h <= 12; h++) { // S1, S2, S3 e S4
            Consultas.agendar(p.usuario(), m.id(), hora(dia, h));
        }

        Response r = Relatorios.doAdmin(relatorio, hora(dia, 9), hora(dia, 11));

        if ("consultas-por-status".equals(relatorio)) {
            assertEquals(2, ((Number) r.path("totais.AGENDADA")).intValue(),
                    "Só S1 e S2 deveriam contar (de inclusivo, ate exclusivo)");
        } else {
            assertEquals(1, medicos(r).size(), "Só o médico do teste deveria aparecer: " + r.asString());
            assertEquals(m.id(), medicos(r).get(0).get("medicoId"), "O médico do teste deveria aparecer");
            assertEquals(2, ((Number) medicos(r).get(0).get("total")).intValue(), "O total do médico deveria ser 2");
        }
    }

    @Test
    @Tag("E2E-005-04")
    @DisplayName("E2E-005-04 O relatório por médico conta só as AGENDADA")
    void porMedicoContaSoAgendada() {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Paciente p = Cadastros.paciente();
        Medico a = medicoNovo();
        Medico b = medicoNovo();
        Medico c = medicoNovo();
        Consultas.agendar(p.usuario(), a.id(), hora(dia, 9));
        Consultas.agendar(p.usuario(), a.id(), hora(dia, 10));
        cancelar(p, Consultas.agendar(p.usuario(), a.id(), hora(dia, 11)));
        cancelar(p, Consultas.agendar(p.usuario(), b.id(), hora(dia, 12)));
        Consultas.agendar(p.usuario(), c.id(), hora(dia, 13));

        Response r = Relatorios.doAdmin("consultas-por-medico", dia, dia.plusDays(1));

        List<Map<String, Object>> lista = medicos(r);
        assertEquals(List.of(a.id(), c.id()), lista.stream().map(i -> i.get("medicoId")).toList(),
                "Só A e C deveriam aparecer (B só tem CANCELADA): " + r.asString());
        assertEquals(List.of(2, 1), lista.stream().map(i -> ((Number) i.get("total")).intValue()).toList(),
                "Os totais deveriam ser 2 para A e 1 para C");
    }

    @Test
    @Tag("E2E-005-05")
    @DisplayName("E2E-005-05 Médicos vêm do maior total para o menor, e empates por nome")
    void porMedicoOrdenado() {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Paciente p = Cadastros.paciente();
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Medico carla = Cadastros.medico("Carla " + Dados.token(), e);
        Medico beto = Cadastros.medico("Beto " + Dados.token(), e);
        Medico zelia = Cadastros.medico("Zélia " + Dados.token(), e);
        Consultas.agendar(p.usuario(), carla.id(), hora(dia, 9));
        Consultas.agendar(p.usuario(), beto.id(), hora(dia, 10));
        Consultas.agendar(p.usuario(), zelia.id(), hora(dia, 11));
        Consultas.agendar(p.usuario(), zelia.id(), hora(dia, 12));

        Response r = Relatorios.doAdmin("consultas-por-medico", dia, dia.plusDays(1));

        assertEquals(List.of(zelia.id(), beto.id(), carla.id()),
                medicos(r).stream().map(i -> i.get("medicoId")).toList(),
                "A ordem deveria ser Zélia (2), Beto (1), Carla (1): " + r.asString());
    }

    @Test
    @Tag("E2E-005-06")
    @DisplayName("E2E-005-06 Cada item do relatório por médico traz id, nome, especialidade e total")
    void itemDoRelatorioPorMedico() {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Medico m = Cadastros.medico("Ana Souza " + Dados.token(), e);
        Consultas.agendar(Cadastros.paciente().usuario(), m.id(), hora(dia, 10));

        Response r = Relatorios.doAdmin("consultas-por-medico", dia, dia.plusDays(1));

        assertEquals(1, medicos(r).size(), "Deveria haver 1 item: " + r.asString());
        Map<String, Object> item = medicos(r).get(0);
        assertEquals(m.id(), item.get("medicoId"), "medicoId");
        assertEquals(m.nome(), item.get("nome"), "nome");
        assertEquals(e.nome(), item.get("especialidade"), "especialidade");
        assertEquals(1, ((Number) item.get("total")).intValue(), "total");
    }

    @Test
    @Tag("E2E-005-07")
    @DisplayName("E2E-005-07 O relatório usa a especialidade atual do médico")
    void usaAEspecialidadeAtual() {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Medico m = medicoNovo();
        Consultas.agendar(Cadastros.paciente().usuario(), m.id(), hora(dia, 10));
        Especialidade nova = Cadastros.especialidade("Neurologia");
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", m.nome());
        corpo.put("especialidadeId", nova.id());
        Verifica.status(Api.como(admin).body(corpo).put("/medicos/" + m.id()), 200, "PUT /medicos/{id}");

        Response r = Relatorios.doAdmin("consultas-por-medico", dia, dia.plusDays(1));

        assertEquals(1, medicos(r).size(), "Deveria haver 1 item: " + r.asString());
        assertEquals(nova.nome(), medicos(r).get(0).get("especialidade"), "A especialidade deveria ser a atual");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos08")
    @Tag("E2E-005-08")
    @DisplayName("E2E-005-08 Período inválido dá 400")
    void periodoInvalido(String nomeDoCaso, String relatorio, String de, String ate) {
        ZonedDateTime prova = Horarios.diaExclusivo();
        Relatorios.doAdmin(relatorio, prova, prova.plusDays(1)); // prova que o endpoint existe
        ZonedDateTime t0 = Horarios.diaExclusivo();
        ZonedDateTime t1 = t0.plusDays(1);
        Map<String, String> params = new LinkedHashMap<>();
        if (de != null) {
            params.put("de", Horarios.query("t1".equals(de) ? t1 : "t0".equals(de) ? t0 : null, de));
        }
        if (ate != null) {
            params.put("ate", Horarios.query("t1".equals(ate) ? t1 : "t0".equals(ate) ? t0 : null, ate));
        }

        Response r = Relatorios.pedir(admin, relatorio, params);

        Verifica.status(r, 400, "GET /relatorios/" + relatorio + " com " + params);
    }

    static Stream<Arguments> casos08() {
        return Stream.of("consultas-por-status", "consultas-por-medico").flatMap(rel -> Stream.of(
                Arguments.of(rel + ": sem de", rel, null, "t1"),
                Arguments.of(rel + ": sem ate", rel, "t0", null),
                Arguments.of(rel + ": de depois de ate", rel, "t1", "t0"),
                Arguments.of(rel + ": de igual a ate", rel, "t0", "t0"),
                Arguments.of(rel + ": de=ontem e ate=hoje", rel, "ontem", "hoje")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos09")
    @Tag("E2E-005-09")
    @DisplayName("E2E-005-09 Só o ADMIN vê relatórios, mesmo com o resultado em cache")
    void soOAdminVeRelatorios(String nomeDoCaso, String ator, String relatorio, int status) {
        ZonedDateTime dia = Horarios.diaExclusivo();
        Relatorios.doAdmin(relatorio, dia, dia.plusDays(1)); // aquece o cache e prova que o endpoint existe
        Keycloak.Usuario usuario = Cadastros.ator(ator);

        Response r = Relatorios.pedir(usuario, relatorio, Relatorios.periodo(dia, dia.plusDays(1)));

        Verifica.status(r, status, "GET /relatorios/" + relatorio + " como " + ator + " com o cache aquecido");
    }

    static Stream<Arguments> casos09() {
        return Stream.of("consultas-por-status", "consultas-por-medico").flatMap(rel -> Stream.of(
                Arguments.of("MEDICO, " + rel, "MEDICO", rel, 403),
                Arguments.of("PACIENTE, " + rel, "PACIENTE", rel, 403),
                Arguments.of("sem token, " + rel, "SEM_TOKEN", rel, 401)));
    }
}
