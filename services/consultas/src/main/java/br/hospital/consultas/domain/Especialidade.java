package br.hospital.consultas.domain;

import java.util.UUID;

public record Especialidade(UUID id, String nome) {

    public Especialidade {
        Validacao.naoVazio(nome, "nome");
    }
}
