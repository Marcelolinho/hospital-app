package br.hospital.consultas.domain;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

public record Medico(UUID id, String nome, String crm, Especialidade especialidade, UUID keycloakUserId) {

    private static final List<String> UFS = List.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT",
            "MS", "MG", "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO");
    private static final Pattern CRM = Pattern.compile("\\d{6}/([A-Z]{2})");

    public Medico {
        validar(nome, crm, keycloakUserId);
    }

    /** Validação que o serviço faz antes de procurar a especialidade, para 400 vir antes de 422. */
    public static void validar(String nome, String crm, UUID keycloakUserId) {
        Validacao.naoVazio(nome, "nome");
        Validacao.naoVazio(crm, "crm");
        var m = CRM.matcher(crm);
        Validacao.exigir(m.matches() && UFS.contains(m.group(1)), "crm inválido");
        Validacao.exigir(keycloakUserId != null, "keycloakUserId é obrigatório");
    }

    public Medico comNomeEEspecialidade(String novoNome, Especialidade nova) {
        return new Medico(id, novoNome, crm, nova, keycloakUserId);
    }
}
