package br.hospital.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/** Datas sempre calculadas do relógio, no fuso America/Sao_Paulo. */
final class Horarios {

    static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    private static final DateTimeFormatter QUERY = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");

    private Horarios() {
    }

    /** Meia-noite em São Paulo de um dia sorteado entre 2100 e 2999, para não colidir com outros testes. */
    static ZonedDateTime diaExclusivo() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return LocalDate.of(2100 + r.nextInt(900), 1 + r.nextInt(12), 1 + r.nextInt(28)).atStartOfDay(SP);
    }

    static ZonedDateTime as(ZonedDateTime dia, int hora, int minuto) {
        return dia.withHour(hora).withMinute(minuto);
    }

    /** Primeiro início em :00 ou :30 depois de agora + horas. */
    static ZonedDateTime daquiA(int horas) {
        ZonedDateTime base = ZonedDateTime.now(SP).plusHours(horas);
        ZonedDateTime a = primeiroDepois(base, 0);
        ZonedDateTime b = primeiroDepois(base, 30);
        return a.isBefore(b) ? a : b;
    }

    /** Primeiro instante depois de {@code t} cujo minuto é {@code minuto}, com segundos zerados. */
    static ZonedDateTime primeiroDepois(ZonedDateTime t, int minuto) {
        ZonedDateTime c = t.truncatedTo(java.time.temporal.ChronoUnit.HOURS).withMinute(minuto);
        while (!c.isAfter(t)) {
            c = c.plusHours(1);
        }
        return c;
    }

    /** ISO-8601 com o offset de São Paulo, como no corpo do POST. */
    static String iso(ZonedDateTime t) {
        return t.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /** O mesmo instante escrito com outro offset ("Z" para UTC). */
    static String iso(ZonedDateTime t, ZoneOffset offset) {
        return t.withZoneSameInstant(offset).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /** Valor para query string, em UTC com offset "+00:00"; o RestAssured codifica o "+" como %2B. */
    static String query(ZonedDateTime t) {
        return t.withZoneSameInstant(ZoneOffset.UTC).format(QUERY);
    }

    /** Valor para query string; textos que não são data (por exemplo "ontem") passam como estão. */
    static String query(ZonedDateTime t, String textoLivre) {
        return t == null ? textoLivre : query(t);
    }

    static void mesmoInstante(Object texto, ZonedDateTime esperado, String acao) {
        assertEquals(esperado.toInstant(), OffsetDateTime.parse((String) texto).toInstant(),
                acao + ": \"inicio\" deveria ser o mesmo instante pedido, mas foi " + texto);
    }
}
