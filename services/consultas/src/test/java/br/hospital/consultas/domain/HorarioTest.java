package br.hospital.consultas.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class HorarioTest {

    private static final Instant AGORA = Instant.parse("2030-01-01T12:00:00Z");

    private static Instant em(String iso) {
        return OffsetDateTime.parse(iso).toInstant();
    }

    @Test
    void slotValidoIndependeDoOffsetEnviado() {
        assertNull(Horario.violacao(em("2031-03-10T14:30:00-03:00"), AGORA));
        assertNull(Horario.violacao(em("2031-03-10T17:30:00Z"), AGORA));
        assertNull(Horario.violacao(em("2031-03-11T03:15:00+09:45"), AGORA)); // 14:30 em São Paulo
    }

    @Test
    void slotInvalidoTemPrioridadeSobreOPassado() {
        assertEquals(Motivo.SLOT_INVALIDO, Horario.violacao(em("2031-03-10T14:15:00-03:00"), AGORA));
        assertEquals(Motivo.SLOT_INVALIDO, Horario.violacao(em("2031-03-10T14:30:15-03:00"), AGORA));
        assertEquals(Motivo.SLOT_INVALIDO, Horario.violacao(em("2020-03-10T14:15:00-03:00"), AGORA));
    }

    @Test
    void inicioQueNaoEFuturoNoProcessamentoEPassado() {
        assertEquals(Motivo.DATA_NO_PASSADO, Horario.violacao(em("2020-03-10T14:30:00-03:00"), AGORA));
        // 09:00 em São Paulo é 12:00Z: igual a agora não é futuro
        assertEquals(Motivo.DATA_NO_PASSADO, Horario.violacao(em("2030-01-01T09:00:00-03:00"), AGORA));
        assertNull(Horario.violacao(em("2030-01-01T09:30:00-03:00"), AGORA));
    }
}
