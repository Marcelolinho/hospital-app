package br.hospital.consultas.application;

import java.time.Instant;
import java.util.UUID;

public record ComandoAgendar(UUID id, UUID medicoId, String pacienteSub, Instant inicio) {
}
