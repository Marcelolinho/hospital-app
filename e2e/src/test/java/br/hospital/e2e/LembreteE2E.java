package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.e2e.Cadastros.Especialidade;
import br.hospital.e2e.Cadastros.Medico;
import br.hospital.e2e.Cadastros.Paciente;
import br.hospital.e2e.Twilio.Sms;
import io.restassured.response.Response;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec 004: lembretes por SMS (E2E-004-01 a 06). */
class LembreteE2E {

    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");

    /** Paciente com telefone próprio e uma consulta AGENDADA, de médico novo, no horário dado. */
    private record Caso(Paciente paciente, Especialidade especialidade, Medico medico, ZonedDateTime inicio, String consulta) {

        String telefone() {
            return paciente.telefone();
        }

        String corpoEsperado() {
            return "Lembrete: consulta com " + medico.nome() + " (" + especialidade.nome() + ") em "
                    + inicio.withZoneSameInstant(Horarios.SP).format(DATA_HORA) + ".";
        }
    }

    private static Paciente pacienteCom(String telefone) {
        Map<String, Object> corpo = Cadastros.corpoPaciente();
        corpo.put("telefone", telefone);
        return Cadastros.paciente(Cadastros.usuarioPaciente(), corpo);
    }

    private static Caso agendado(Paciente p, int horas) {
        Especialidade e = Cadastros.especialidade("Cardiologia");
        Medico m = Cadastros.medico("Ana Souza " + Dados.token(), e);
        ZonedDateTime inicio = Horarios.daquiA(horas);
        return new Caso(p, e, m, inicio, Consultas.agendar(p.usuario(), m.id(), inicio));
    }

    private static Caso agendado(int horas) {
        return agendado(Cadastros.paciente(), horas);
    }

    @Test
    @Tag("E2E-004-01")
    @DisplayName("E2E-004-01 Consulta dentro da janela de 24h recebe o SMS")
    void consultaNaJanelaRecebeSms() {
        Caso c = agendado(3);

        List<Sms> sms = Twilio.aguardarAoMenos(c.telefone(), 1, Duration.ofSeconds(30));

        assertEquals(1, sms.size(), "Deveria haver exatamente 1 SMS para " + c.telefone());
        Sms s = sms.get(0);
        assertEquals(Twilio.CAMINHO, s.url(), "O envio deveria usar o caminho do Twilio com o SID configurado");
        String basic = "Basic " + Base64.getEncoder().encodeToString((Twilio.SID + ":" + Twilio.TOKEN).getBytes());
        assertEquals(basic, s.authorization(), "O envio deveria usar Basic auth com o SID e o token do compose");
        assertEquals(Twilio.FROM, s.from(), "From deveria ser o TWILIO_FROM");
        assertEquals(c.corpoEsperado(), s.body(), "O texto do SMS difere do esperado");
    }

    @Test
    @Tag("E2E-004-02")
    @DisplayName("E2E-004-02 A mesma consulta não recebe um segundo lembrete")
    void semSegundoLembrete() {
        Caso c = agendado(3);
        Twilio.aguardarAoMenos(c.telefone(), 1, Duration.ofSeconds(30));

        Twilio.manterDuranteCiclos(c.telefone(), 1, 3);
    }

    @Test
    @Tag("E2E-004-03")
    @DisplayName("E2E-004-03 Consulta fora da janela de 24h não recebe SMS")
    void foraDaJanelaNaoRecebe() {
        Caso longe = agendado(48);
        Caso perto = agendado(3);
        // o serviço está enviando: a outra consulta, dentro da janela, recebe o SMS dela
        Twilio.aguardarAoMenos(perto.telefone(), 1, Duration.ofSeconds(30));

        Twilio.manterDuranteCiclos(longe.telefone(), 0, 3);
    }

    @Test
    @Tag("E2E-004-04")
    @DisplayName("E2E-004-04 Consulta REJEITADA não gera lembrete")
    void rejeitadaNaoGeraLembrete() {
        Paciente p = Cadastros.paciente();
        String id = Consultas.solicitar(p.usuario(), Dados.uuid(), Horarios.daquiA(3));
        Response r = Consultas.aguardar(p.usuario(), id);
        Consultas.confere(r, "REJEITADA", "MEDICO_NAO_ENCONTRADO", "consulta com médico inexistente");
        Caso valida = agendado(3);
        // o serviço está enviando: a consulta válida recebe o SMS dela
        Twilio.aguardarAoMenos(valida.telefone(), 1, Duration.ofSeconds(30));

        Twilio.manterDuranteCiclos(p.telefone(), 0, 3);
    }

    @ParameterizedTest(name = "Twilio responde {0}")
    @ValueSource(ints = {500, 400})
    @Tag("E2E-004-05")
    @DisplayName("E2E-004-05 Falha do Twilio não grava o lembrete e o envio é tentado de novo")
    void falhaDoTwilioETentaDeNovo(int falha) {
        String telefone = Dados.telefone();
        try (Twilio.Stubs stubs = new Twilio.Stubs()) {
            stubs.duasFalhasEDepoisSucesso(telefone, falha);
            Caso c = agendado(pacienteCom(telefone), 3);

            List<Sms> sms = Twilio.aguardarAoMenos(telefone, 3, Duration.ofSeconds(60));

            assertEquals(3, sms.size(), "Deveria haver 3 chamadas (2 falhas e 1 sucesso) para " + telefone);
            assertEquals(c.corpoEsperado(), sms.get(2).body(), "A chamada de sucesso deveria levar o texto da consulta");
            Twilio.manterDuranteCiclos(telefone, 3, 3);
        }
    }

    @Test
    @Tag("E2E-004-06")
    @DisplayName("E2E-004-06 A falha no envio de um paciente não impede o lembrete dos demais")
    void falhaDeUmNaoImpedeOsDemais() {
        String t1 = Dados.telefone();
        try (Twilio.Stubs stubs = new Twilio.Stubs()) {
            stubs.sempre(t1, 500);
            Caso c1 = agendado(pacienteCom(t1), 3);
            Caso c2 = agendado(3);

            List<Sms> doSegundo = Twilio.aguardarAoMenos(c2.telefone(), 1, Duration.ofSeconds(30));

            assertEquals(1, doSegundo.size(), "O segundo paciente deveria receber exatamente 1 SMS");
            assertEquals(c2.corpoEsperado(), doSegundo.get(0).body(), "O texto do SMS do segundo paciente difere do esperado");
            List<Sms> tentativas = Twilio.aguardarAoMenos(t1, 2, Duration.ofSeconds(30));
            assertTrue(tentativas.size() >= 2, "O serviço deveria seguir tentando enviar para " + c1.telefone());
        }
    }

    @Test
    @Tag("E2E-004-07")
    @DisplayName("E2E-004-07 Twilio lento que aceita o envio: o paciente recebe no máximo 2 SMS")
    void twilioLentoNaoGeraSmsRepetido() {
        String telefone = Dados.telefone();
        try (Twilio.Stubs stubs = new Twilio.Stubs()) {
            stubs.lento(telefone, 7_000); // mais que o timeout de leitura do serviço (5 s)
            agendado(pacienteCom(telefone), 3);

            Twilio.aguardarAoMenos(telefone, 1, Duration.ofSeconds(30));

            // o código antigo repetia cerca de 1 SMS a cada 10 s: em 60 s passaria bem de 2
            Twilio.manterNoMaximo(telefone, 2, Duration.ofSeconds(60));
        }
    }
}
