package br.hospital.lembretes;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Twilio por HTTP direto, sem o SDK: POST de formulário em UTF-8 com Basic auth. Sucesso é 201.
 *
 * O resultado diz se o SMS pode ter saído: {@link FalhaCerta} (a requisição não chegou ou foi recusada) ou
 * {@link Incerto} (o envio pode ter acontecido). Na dúvida, incerto. Os motivos têm só status ou classe do erro:
 * nunca telefone, texto ou credenciais.
 */
class TwilioClient {

    sealed interface Resultado {
    }

    record Enviado(String sid) implements Resultado {
    }

    record FalhaCerta(String motivo) implements Resultado {
    }

    record Incerto(String motivo) implements Resultado {
    }

    private static final Pattern SID = Pattern.compile("\"sid\"\\s*:\\s*\"([^\"]+)\"");

    private final HttpClient http;
    private final URI uri;
    private final String autorizacao;
    private final String from;
    private final Duration timeoutLeitura;

    TwilioClient(String baseUrl, String sid, String token, String from, Duration timeoutConexao, Duration timeoutLeitura) {
        for (var e : Map.of("TWILIO_ACCOUNT_SID", String.valueOf(sid), "TWILIO_AUTH_TOKEN", String.valueOf(token),
                "TWILIO_FROM", String.valueOf(from), "TWILIO_BASE_URL", String.valueOf(baseUrl)).entrySet()) {
            if (e.getValue().isBlank() || e.getValue().equals("null")) {
                throw new IllegalStateException("A variável de ambiente " + e.getKey() + " é obrigatória");
            }
        }
        // HTTP/1.1 fixo. O HttpClient do JDK só reenvia sozinho requisições idempotentes (o POST não, a menos que
        // jdk.httpclient.enableAllMethodRetry=true, que aqui não está); um teste confere isso.
        this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(timeoutConexao).build();
        this.uri = URI.create(baseUrl.replaceAll("/+$", "") + "/2010-04-01/Accounts/" + sid + "/Messages.json");
        this.autorizacao = "Basic " + Base64.getEncoder().encodeToString((sid + ":" + token).getBytes(StandardCharsets.UTF_8));
        this.from = from;
        this.timeoutLeitura = timeoutLeitura;
    }

    Resultado enviar(String para, String corpo) {
        String formulario = "To=" + codificar(para) + "&From=" + codificar(from) + "&Body=" + codificar(corpo);
        var req = HttpRequest.newBuilder(uri).timeout(timeoutLeitura)
                .header("Authorization", autorizacao)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(formulario, StandardCharsets.UTF_8)).build();
        try {
            var resposta = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resposta.statusCode() == 201) {
                var m = SID.matcher(resposta.body());
                return new Enviado(m.find() ? m.group(1) : "desconhecido");
            }
            return new FalhaCerta("HTTP " + resposta.statusCode()); // 4xx e 5xx: o SMS não saiu
        } catch (IOException e) {
            return classificar(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Incerto("InterruptedException");
        }
    }

    /**
     * Só é falha certa o que acontece antes de qualquer byte da requisição sair: conexão recusada, host que não
     * resolve, sem rota e timeout de conexão. Timeout de leitura, conexão perdida e o resto são incertos.
     */
    static Resultado classificar(IOException e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof HttpConnectTimeoutException || t instanceof ConnectException
                    || t instanceof UnknownHostException || t instanceof NoRouteToHostException) {
                return new FalhaCerta(e.getClass().getSimpleName());
            }
        }
        return new Incerto(e.getClass().getSimpleName());
    }

    private static String codificar(String valor) {
        return URLEncoder.encode(valor, StandardCharsets.UTF_8);
    }
}
