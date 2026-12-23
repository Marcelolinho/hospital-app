package br.hospital.consultas.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import br.hospital.consultas.domain.ValidacaoException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DatasTest {

    @Test
    void aceitaIsoComOffsetEConverteParaInstante() {
        assertEquals(Instant.parse("2100-03-10T17:30:00Z"), Datas.instante("2100-03-10T14:30:00-03:00"));
        assertEquals(Instant.parse("2100-03-10T17:30:00Z"), Datas.instante("2100-03-10T17:30:00+00:00"));
        assertNull(Datas.instante(null));
    }

    /** ISO válido mas além do que o Postgres guarda dava 500; sem offset ou texto livre já davam 400. */
    @ParameterizedTest
    @ValueSource(strings = {"+999999999-01-01T00:00:00Z", "+294277-01-01T00:00:00Z", "+10000-01-01T00:00:00Z",
            "-0001-01-01T00:00:00Z", "-999999999-01-01T00:00:00Z", "ontem", "2100-03-10T14:30:00", ""})
    void recusaForaDoIntervaloOuMalFormada(String texto) {
        assertThrows(ValidacaoException.class, () -> Datas.instante(texto));
    }
}
