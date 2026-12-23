package br.hospital.relatorios;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/**
 * Período do relatório: de inclusivo e ate exclusivo, em instantes. Mesmo período com offsets diferentes dá o mesmo
 * valor (e a mesma chave de cache). Anos de 0001 a 9999: o Postgres recusa datas muito além disso, e era 500.
 */
record Periodo(Instant de, Instant ate) {

    static Periodo de(String de, String ate) {
        var inicio = instante(de, "de");
        var fim = instante(ate, "ate");
        if (!inicio.isBefore(fim)) {
            throw new PeriodoInvalidoException("de deve ser anterior a ate");
        }
        return new Periodo(inicio, fim);
    }

    private static Instant instante(String texto, String campo) {
        if (texto == null || texto.isBlank()) {
            throw new PeriodoInvalidoException(campo + " é obrigatório");
        }
        try {
            var data = OffsetDateTime.parse(texto);
            if (data.getYear() < 1 || data.getYear() > 9999) {
                throw new PeriodoInvalidoException(campo + " fora do intervalo aceito (anos 0001 a 9999)");
            }
            return data.toInstant();
        } catch (DateTimeParseException e) {
            throw new PeriodoInvalidoException(campo + " inválido: use ISO-8601 com offset");
        }
    }
}
