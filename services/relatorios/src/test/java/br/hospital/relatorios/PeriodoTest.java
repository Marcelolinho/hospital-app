package br.hospital.relatorios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PeriodoTest {

    @Test
    void offsetsDiferentesDaoOMesmoPeriodoEAMesmaChave() {
        var a = Periodo.de("2031-03-10T10:00:00-03:00", "2031-03-11T10:00:00-03:00");
        var b = Periodo.de("2031-03-10T13:00:00Z", "2031-03-11T22:45:00+09:45");

        assertEquals(new Periodo(Instant.parse("2031-03-10T13:00:00Z"), Instant.parse("2031-03-11T13:00:00Z")), a);
        assertEquals(a, b);
        assertEquals(RelatorioService.chave("consultas-por-status", a), RelatorioService.chave("consultas-por-status", b));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "ontem", "2031-03-10T10:00:00", "2031-03-10", "+999999999-01-01T00:00:00Z",
            "+294277-01-01T00:00:00Z", "+10000-01-01T00:00:00Z", "-0001-01-01T00:00:00Z"})
    void recusaDeInvalidoOuForaDoIntervalo(String texto) {
        assertThrows(PeriodoInvalidoException.class, () -> Periodo.de(texto, "2031-03-11T10:00:00Z"));
        assertThrows(PeriodoInvalidoException.class, () -> Periodo.de("2031-03-10T10:00:00Z", texto));
    }

    @Test
    void deDeveSerAnteriorAAte() {
        assertThrows(PeriodoInvalidoException.class, () -> Periodo.de("2031-03-10T10:00:00Z", "2031-03-10T10:00:00Z"));
        assertThrows(PeriodoInvalidoException.class, () -> Periodo.de("2031-03-11T10:00:00Z", "2031-03-10T10:00:00Z"));
        // o mesmo instante escrito com offsets diferentes continua sendo igual
        assertThrows(PeriodoInvalidoException.class, () -> Periodo.de("2031-03-10T10:00:00-03:00", "2031-03-10T13:00:00Z"));
    }
}
