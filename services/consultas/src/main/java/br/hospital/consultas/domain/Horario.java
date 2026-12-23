package br.hospital.consultas.domain;

import java.time.Instant;
import java.time.ZoneId;

/** O horário de uma consulta: 30 minutos, começando em :00 ou :30 no fuso de São Paulo, qualquer que seja o offset enviado. */
public final class Horario {

    public static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    private Horario() {
    }

    /** Primeiro motivo de rejeição do horário, ou null. */
    public static Motivo violacao(Instant inicio, Instant agora) {
        var local = inicio.atZone(FUSO);
        boolean slot = (local.getMinute() == 0 || local.getMinute() == 30) && local.getSecond() == 0 && local.getNano() == 0;
        if (!slot) {
            return Motivo.SLOT_INVALIDO;
        }
        return inicio.isAfter(agora) ? null : Motivo.DATA_NO_PASSADO;
    }
}
