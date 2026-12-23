package br.hospital.e2e;

/** Endereços do ambiente sob teste; os padrões são os da spec 000. */
final class Ambiente {

    static final String GATEWAY_URL = env("GATEWAY_URL", "http://localhost:8080");
    static final String KEYCLOAK_URL = env("KEYCLOAK_URL", "http://localhost:8081");
    static final String WIREMOCK_URL = env("WIREMOCK_URL", "http://localhost:8089");
    static final String REALM = "hospital";

    private Ambiente() {
    }

    private static String env(String nome, String padrao) {
        String valor = System.getenv(nome);
        return valor == null || valor.isBlank() ? padrao : valor;
    }
}
