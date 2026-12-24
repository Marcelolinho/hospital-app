package br.hospital.consultas.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Mudança de estado do sistema, publicada dentro da transação; o adaptador de saída só registra depois do commit (um
 * rollback não deixa rastro). Só identificadores: nunca nome, CPF, CRM nem telefone. {@code instante} é o do relógio do
 * serviço ao processar a operação.
 */
public record FatoAuditado(Ator ator, Acao acao, UUID recursoId, String motivo, Instant instante) {
}
