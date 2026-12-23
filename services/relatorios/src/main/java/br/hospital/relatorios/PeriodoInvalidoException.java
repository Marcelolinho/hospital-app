package br.hospital.relatorios;

class PeriodoInvalidoException extends RuntimeException {
    PeriodoInvalidoException(String mensagem) {
        super(mensagem);
    }
}
