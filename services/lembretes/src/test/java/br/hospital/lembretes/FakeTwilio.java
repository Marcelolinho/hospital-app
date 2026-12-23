package br.hospital.lembretes;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** Twilio falso em memória: guarda as chamadas e responde conforme o comportamento definido pelo teste. */
class FakeTwilio implements AutoCloseable {

    record Chamada(String to, String from, String body, String authorization, String caminho) {
    }

    record Resposta(int status, long atrasoMs) {
        static Resposta ok() {
            return new Resposta(201, 0);
        }

        /** Fecha a conexão sem responder: o cliente não sabe se o SMS saiu. */
        static Resposta cairNoMeio() {
            return new Resposta(-1, 0);
        }
    }

    final List<Chamada> chamadas = new CopyOnWriteArrayList<>();
    volatile Function<Chamada, Resposta> comportamento = c -> Resposta.ok();
    private final HttpServer servidor;

    FakeTwilio() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", troca -> {
            String corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> form = new LinkedHashMap<>();
            for (String par : corpo.split("&")) {
                String[] kv = par.split("=", 2);
                form.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
            }
            var chamada = new Chamada(form.get("To"), form.get("From"), form.get("Body"),
                    troca.getRequestHeaders().getFirst("Authorization"), troca.getRequestURI().getPath());
            chamadas.add(chamada);
            var r = comportamento.apply(chamada);
            try {
                Thread.sleep(r.atrasoMs());
                if (r.status() < 0) {
                    return;
                }
                byte[] resposta = "{\"sid\":\"SM123\"}".getBytes(StandardCharsets.UTF_8);
                troca.sendResponseHeaders(r.status(), resposta.length);
                troca.getResponseBody().write(resposta);
            } catch (IOException | InterruptedException e) {
                // o cliente desistiu (timeout)
            } finally {
                troca.close();
            }
        });
        servidor.setExecutor(java.util.concurrent.Executors.newCachedThreadPool()); // respostas lentas não travam as seguintes
        servidor.start();
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    List<Chamada> para(String telefone) {
        return chamadas.stream().filter(c -> telefone.equals(c.to())).toList();
    }

    @Override
    public void close() {
        servidor.stop(0);
    }
}
