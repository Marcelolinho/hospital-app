package br.hospital.consultas.domain;

import java.util.UUID;

public record Paciente(UUID id, String sub, String nome, String cpf, String telefone) {

    public Paciente {
        Validacao.naoVazio(nome, "nome");
        Validacao.exigir(Cpf.valido(cpf), "cpf inválido");
        Validacao.exigir(telefoneValido(telefone), "telefone inválido");
    }

    public Paciente atualizar(String novoNome, String novoTelefone) {
        return new Paciente(id, sub, novoNome, cpf, novoTelefone);
    }

    private static boolean telefoneValido(String telefone) {
        return telefone != null && telefone.matches("\\+[1-9]\\d{6,14}"); // E.164
    }
}
