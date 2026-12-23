package br.hospital.e2e;

import java.util.LinkedHashMap;
import java.util.Map;

/** Criação dos cadastros que os cenários usam como pré-condição; cada passo confere o 201. */
final class Cadastros {

    record Especialidade(String id, String nome) {
    }

    record Medico(String id, String nome, String crm, String keycloakUserId, Especialidade especialidade) {
    }

    record Paciente(Keycloak.Usuario usuario, String id, String nome, String cpf, String telefone) {
    }

    record MedicoComUsuario(Keycloak.Usuario usuario, Medico medico) {
    }

    private Cadastros() {
    }

    static Especialidade especialidade(String prefixo) {
        return especialidadeComNome(prefixo + " " + Dados.token());
    }

    static Especialidade especialidadeComNome(String nome) {
        var r = Verifica.status(Api.como(Keycloak.admin()).body(Map.of("nome", nome)).post("/especialidades"),
                201, "Pré-condição: POST /especialidades \"" + nome + "\"");
        return new Especialidade(r.path("id"), r.path("nome"));
    }

    static void excluirEspecialidade(String id) {
        Verifica.status(Api.como(Keycloak.admin()).delete("/especialidades/" + id), 204,
                "Pré-condição: DELETE /especialidades/" + id);
    }

    /** Corpo válido de POST /medicos; os testes de 400 trocam só o campo em teste. */
    static Map<String, Object> corpoMedico(String nome, Especialidade e) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", nome);
        corpo.put("crm", Dados.crm());
        corpo.put("especialidadeId", e.id());
        corpo.put("keycloakUserId", Dados.uuid());
        return corpo;
    }

    static Medico medico(Especialidade e) {
        return medico("Ana Souza " + Dados.token(), e);
    }

    static Medico medico(String nome, Especialidade e) {
        return medico(corpoMedico(nome, e), e);
    }

    static Medico medico(Map<String, Object> corpo, Especialidade e) {
        var r = Verifica.status(Api.como(Keycloak.admin()).body(corpo).post("/medicos"), 201,
                "Pré-condição: POST /medicos \"" + corpo.get("nome") + "\"");
        return new Medico(r.path("id"), r.path("nome"), r.path("crm"), r.path("keycloakUserId"), e);
    }

    /** Médico cujo keycloakUserId é o sub de um usuário MEDICO real do Keycloak. */
    static MedicoComUsuario medicoComUsuario() {
        Keycloak.Usuario usuario = Keycloak.criarUsuario("MEDICO");
        Especialidade e = especialidade("Cardiologia");
        Map<String, Object> corpo = corpoMedico("Ana Souza " + Dados.token(), e);
        corpo.put("keycloakUserId", usuario.sub());
        return new MedicoComUsuario(usuario, medico(corpo, e));
    }

    static void excluirMedico(String id) {
        Verifica.status(Api.como(Keycloak.admin()).delete("/medicos/" + id), 204, "Pré-condição: DELETE /medicos/" + id);
    }

    /** Corpo válido de POST /pacientes/me. */
    static Map<String, Object> corpoPaciente() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", "João Lima " + Dados.token());
        corpo.put("cpf", Dados.cpf());
        corpo.put("telefone", Dados.telefone());
        return corpo;
    }

    /** Usuário PACIENTE novo, ainda sem cadastro. */
    static Keycloak.Usuario usuarioPaciente() {
        return Keycloak.criarUsuario("PACIENTE");
    }

    static Paciente paciente() {
        return paciente(usuarioPaciente(), corpoPaciente());
    }

    static Paciente paciente(Keycloak.Usuario usuario, Map<String, Object> corpo) {
        var r = Verifica.status(Api.como(usuario).body(corpo).post("/pacientes/me"), 201,
                "Pré-condição: POST /pacientes/me");
        return new Paciente(usuario, r.path("id"), r.path("nome"), r.path("cpf"), r.path("telefone"));
    }

    /** ADMIN, MEDICO ou PACIENTE (usuários novos), ou null para "sem token". */
    static Keycloak.Usuario ator(String ator) {
        return switch (ator) {
            case "ADMIN" -> Keycloak.admin();
            case "SEM_TOKEN" -> null;
            default -> Keycloak.criarUsuario(ator);
        };
    }
}
