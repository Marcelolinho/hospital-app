package br.hospital.consultas.adapter.in.messaging;

public class ComandoIlegivelException extends RuntimeException {

    public ComandoIlegivelException() {
        super("comando ilegível");
    }
}
