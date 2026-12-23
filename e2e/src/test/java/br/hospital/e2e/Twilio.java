package br.hospital.e2e;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.awaitility.core.ConditionTimeoutException;

/** O WireMock que faz o papel do Twilio, pela API /__admin. */
final class Twilio {

    static final String SID = "AC00000000000000000000000000000000";
    static final String TOKEN = "token-falso";
    static final String FROM = "+15005550006";
    /** LEMBRETE_INTERVALO no compose. */
    static final Duration CICLO = Duration.ofSeconds(5);
    static final String CAMINHO = "/2010-04-01/Accounts/" + SID + "/Messages.json";

    record Sms(String to, String from, String body, String authorization, String url) {
    }

    private Twilio() {
    }

    /** Casa o campo To do formulário; o "+" do telefone chega como %2B. */
    private static String regexDoTo(String telefone) {
        return "(.*&)?To=%2[Bb]" + telefone.substring(1) + "(&.*)?";
    }

    private static Map<String, Object> filtroDoTo(String telefone) {
        return Map.of("matches", regexDoTo(telefone));
    }

    /** Envios recebidos pelo WireMock com To igual ao telefone. */
    static List<Sms> enviados(String telefone) {
        Response r = given().baseUri(Ambiente.WIREMOCK_URL).contentType(ContentType.JSON)
                .body(Map.of("method", "POST", "urlPath", CAMINHO, "bodyPatterns", List.of(filtroDoTo(telefone))))
                .post("/__admin/requests/find");
        assertEquals(200, r.statusCode(), "WireMock: /__admin/requests/find respondeu " + r.statusCode() + ": " + r.asString());
        List<Sms> lista = new ArrayList<>();
        for (Map<String, Object> item : r.jsonPath().<List<Map<String, Object>>>get("requests")) {
            // /requests/find devolve as requisições diretamente; /requests, embrulhadas em "request"
            @SuppressWarnings("unchecked")
            Map<String, Object> req = item.containsKey("request") ? (Map<String, Object>) item.get("request") : item;
            Map<String, String> form = formulario((String) req.get("body"));
            @SuppressWarnings("unchecked")
            Map<String, Object> headers = (Map<String, Object>) req.get("headers");
            String auth = headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("Authorization"))
                    .map(e -> String.valueOf(e.getValue())).findFirst().orElse(null);
            lista.add(new Sms(form.get("To"), form.get("From"), form.get("Body"), auth, (String) req.get("url")));
        }
        return lista;
    }

    private static Map<String, String> formulario(String corpo) {
        Map<String, String> campos = new LinkedHashMap<>();
        for (String par : corpo.split("&")) {
            String[] kv = par.split("=", 2);
            campos.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return campos;
    }

    /** Espera, por até o limite, que o WireMock tenha recebido ao menos {@code n} envios para o telefone. */
    static List<Sms> aguardarAoMenos(String telefone, int n, Duration limite) {
        try {
            await().atMost(limite).pollInterval(Duration.ofMillis(500)).until(() -> enviados(telefone).size() >= n);
        } catch (ConditionTimeoutException e) {
            fail("O WireMock não recebeu " + n + " SMS com To=" + telefone + " em " + limite.toSeconds()
                    + " s; recebeu " + enviados(telefone).size());
        }
        return enviados(telefone);
    }

    /** Confere que o total de envios para o telefone não passa de {@code maximo} durante {@code duracao}. */
    static void manterNoMaximo(String telefone, int maximo, Duration duracao) {
        try {
            await().during(duracao).atMost(duracao.plusSeconds(10)).pollInterval(Duration.ofMillis(500))
                    .until(() -> enviados(telefone).size() <= maximo);
        } catch (ConditionTimeoutException e) {
            fail("O total de SMS com To=" + telefone + " deveria ficar em no máximo " + maximo + " por "
                    + duracao.toSeconds() + " s, mas chegou a " + enviados(telefone).size());
        }
    }

    /** Confere que o total de envios para o telefone se mantém em {@code esperado} durante {@code ciclos} ciclos. */
    static void manterDuranteCiclos(String telefone, int esperado, int ciclos) {
        Duration janela = CICLO.multipliedBy(ciclos);
        try {
            await().during(janela).atMost(janela.plusSeconds(10)).pollInterval(Duration.ofMillis(500))
                    .until(() -> enviados(telefone).size() == esperado);
        } catch (ConditionTimeoutException e) {
            fail("O total de SMS com To=" + telefone + " deveria seguir em " + esperado + " por " + ciclos
                    + " ciclos, mas foi " + enviados(telefone).size());
        }
    }

    /** Stubs do teste no WireMock; {@link #close()} os remove, mesmo se o teste falhar. */
    static final class Stubs implements AutoCloseable {

        private final List<String> ids = new ArrayList<>();

        /** Responde {@code status} a toda chamada com To igual ao telefone. */
        void sempre(String telefone, int status) {
            criar(telefone, status, null, null, null, 0);
        }

        /** Aceita o envio (201), mas responde só depois de {@code atrasoMs}. */
        void lento(String telefone, int atrasoMs) {
            criar(telefone, 201, null, null, null, atrasoMs);
        }

        /** Responde {@code status} às duas primeiras chamadas e 201 às seguintes, por estado de cenário. */
        void duasFalhasEDepoisSucesso(String telefone, int status) {
            String cenario = "e2e-" + UUID.randomUUID();
            criar(telefone, status, cenario, "Started", "falha-1", 0);
            criar(telefone, status, cenario, "falha-1", "falha-2", 0);
            criar(telefone, 201, cenario, "falha-2", null, 0);
        }

        private void criar(String telefone, int status, String cenario, String estado, String proximo, int atrasoMs) {
            Map<String, Object> mapping = new LinkedHashMap<>();
            mapping.put("priority", 1);
            mapping.put("request", Map.of("method", "POST", "urlPath", CAMINHO, "bodyPatterns", List.of(filtroDoTo(telefone))));
            Map<String, Object> resposta = new LinkedHashMap<>();
            resposta.put("status", status);
            resposta.put("headers", Map.of("Content-Type", "application/json"));
            resposta.put("body", status == 201 ? "{\"sid\": \"SM" + UUID.randomUUID().toString().replace("-", "") + "\"}"
                    : "{\"code\": " + status + "}");
            if (atrasoMs > 0) {
                resposta.put("fixedDelayMilliseconds", atrasoMs);
            }
            mapping.put("response", resposta);
            if (cenario != null) {
                mapping.put("scenarioName", cenario);
                mapping.put("requiredScenarioState", estado);
                if (proximo != null) {
                    mapping.put("newScenarioState", proximo);
                }
            }
            Response r = given().baseUri(Ambiente.WIREMOCK_URL).contentType(ContentType.JSON).body(mapping)
                    .post("/__admin/mappings");
            assertEquals(201, r.statusCode(), "WireMock: não criou o stub: " + r.asString());
            ids.add(r.path("id"));
        }

        @Override
        public void close() {
            for (String id : ids) {
                given().baseUri(Ambiente.WIREMOCK_URL).delete("/__admin/mappings/" + id);
            }
        }
    }
}
