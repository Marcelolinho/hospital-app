package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.domain.ValidacaoException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/** Datas de query string: ISO-8601 com offset e ano de 0001 a 9999 (o Postgres recusa o que vai muito além; era 500). */
final class Datas {

    private Datas() {
    }

    static Instant instante(String texto) {
        if (texto == null) {
            return null;
        }
        try {
            var data = OffsetDateTime.parse(texto);
            if (data.getYear() < 1 || data.getYear() > 9999) {
                throw new ValidacaoException("data fora do intervalo aceito (anos 0001 a 9999)");
            }
            return data.toInstant();
        } catch (DateTimeParseException e) {
            throw new ValidacaoException("data inválida: use ISO-8601 com offset");
        }
    }
}
