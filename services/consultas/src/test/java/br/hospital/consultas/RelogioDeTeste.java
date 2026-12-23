package br.hospital.consultas;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Primary;

/** Relógio do sistema, a menos que um teste o fixe com {@link #fixar}; sempre devolva com {@link #soltar}. */
@TestComponent
@Primary
public class RelogioDeTeste extends Clock {

    private volatile Instant fixo;

    public void fixar(Instant instante) {
        fixo = instante;
    }

    public void soltar() {
        fixo = null;
    }

    @Override
    public ZoneId getZone() {
        return ZoneId.of("UTC");
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        Instant f = fixo;
        return f != null ? f : Instant.now();
    }
}
