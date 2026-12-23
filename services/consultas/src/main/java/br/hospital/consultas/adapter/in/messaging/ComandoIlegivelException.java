package br.hospital.consultas.adapter.in.messaging;

class ComandoIlegivelException extends RuntimeException {

    ComandoIlegivelException() {
        super("comando ilegível");
    }
}
