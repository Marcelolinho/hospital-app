package br.hospital.consultas.application;

import br.hospital.consultas.domain.Consulta;
import java.time.Instant;

/** Publicado dentro da transação; o adaptador de mensageria só envia depois do commit. */
public record ConsultaProcessada(Consulta consulta, Instant ocorridoEm) {
}
