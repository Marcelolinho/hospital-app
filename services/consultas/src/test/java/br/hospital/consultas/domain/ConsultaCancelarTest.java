package br.hospital.consultas.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConsultaCancelarTest {

    private static final Instant INICIO = Instant.parse("2031-03-10T13:00:00Z");

    private static Consulta agendada() {
        return Consulta.agendada(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "sub", INICIO, Instant.parse("2030-01-01T00:00:00Z"));
    }

    @Test
    void pacienteExigeExatas24hOuMais() {
        assertEquals(StatusConsulta.CANCELADA, agendada().cancelar(false, INICIO.minus(Duration.ofHours(24))).status());
        assertThrows(RegraDeNegocioException.class,
                () -> agendada().cancelar(false, INICIO.minus(Duration.ofHours(24)).plusNanos(1)));
    }

    @Test
    void adminNaoTemLimiteDeAntecedenciaMasNaoCancelaConsultaJaComecada() {
        assertEquals(StatusConsulta.CANCELADA, agendada().cancelar(true, INICIO.minusNanos(1)).status());
        assertThrows(RegraDeNegocioException.class, () -> agendada().cancelar(true, INICIO));
        assertThrows(RegraDeNegocioException.class, () -> agendada().cancelar(false, INICIO.plusSeconds(1)));
    }

    @Test
    void statusVemAntesDoPrazo() {
        var cancelada = agendada().cancelar(true, INICIO.minus(Duration.ofHours(48)));
        assertThrows(ConflitoException.class, () -> cancelada.cancelar(false, INICIO.plusSeconds(1)));
        assertThrows(ConflitoException.class, () -> agendada().rejeitada(Motivo.MEDICO_OCUPADO).cancelar(true, INICIO.minusSeconds(1)));
    }
}
