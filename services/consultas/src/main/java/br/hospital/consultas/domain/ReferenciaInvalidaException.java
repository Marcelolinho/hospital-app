package br.hospital.consultas.domain;

public class ReferenciaInvalidaException extends RuntimeException {
    public ReferenciaInvalidaException(String mensagem) {
        super(mensagem);
    }
}
