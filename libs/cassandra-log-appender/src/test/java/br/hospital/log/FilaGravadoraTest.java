package br.hospital.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.log.Fakes.Armazem;
import br.hospital.log.Fakes.ConexaoFalsa;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeoutException;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class FilaGravadoraTest {

    final List<String> console = new CopyOnWriteArrayList<>();
    FilaGravadora<RegistroLog> fila;

    @AfterEach
    void fechar() {
        if (fila != null) {
            fila.encerrar(System.nanoTime() + Duration.ofMillis(200).toNanos());
        }
    }

    private FilaGravadora<RegistroLog> nova(int capacidade, int maxEmVoo, ConexaoFalsa conexao) {
        fila = new FilaGravadora<>("logs", capacidade, maxEmVoo, conexao, (a, r) -> a.gravar(r), console::add, Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(2));
        return fila;
    }

    @Test
    void gravaOQueEntra() {
        var armazem = new Armazem();
        nova(100, 8, new ConexaoFalsa(armazem));

        for (int i = 0; i < 20; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }

        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> armazem.gravados.size() == 20);
        assertEquals(0, fila.descartados());
    }

    @Test
    void armazenamentoQueNuncaResponde_oferecerNaoBloqueia_emVooEFilaFicamLimitados() {
        var armazem = new Armazem();
        armazem.comportamento = r -> new CompletableFuture<>(); // pausado: conexão aberta, sem resposta
        nova(50, 4, new ConexaoFalsa(armazem));

        long inicio = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertTrue(ms < 1000, "oferecer levou " + ms + " ms");
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> armazem.emVoo.get() == 4);
        assertTrue(armazem.maxEmVoo.get() <= 4, "em voo: " + armazem.maxEmVoo.get());
        assertTrue(fila.tamanho() <= 50);
        assertTrue(fila.descartados() >= 20_000 - 50 - 4 - 1, "descartados: " + fila.descartados());
    }

    @Test
    void futuroQueNuncaCompletaNaoPrendeAsVagasParaSempre() {
        var armazem = new Armazem();
        armazem.comportamento = r -> new CompletableFuture<>(); // o driver "esquece" de completar
        fila = new FilaGravadora<>("logs", 100, 4, new ConexaoFalsa(armazem), (a, r) -> a.gravar(r), console::add, Duration.ofSeconds(30),
                Duration.ofMillis(300), Duration.ofMinutes(2));
        for (int i = 0; i < 6; i++) {
            fila.oferecer(Fakes.log("preso" + i));
        }
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> fila.falhas() >= 2); // as vagas voltaram por timeout próprio

        armazem.comportamento = r -> CompletableFuture.completedFuture(null); // o Cassandra voltou
        fila.oferecer(Fakes.log("depois"));

        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> armazem.gravados.stream().anyMatch(g -> g instanceof RegistroLog l && l.mensagem().equals("depois")));
    }

    @Test
    void gravacaoQueFalhaVoltaParaAFilaEEhGravadaQuandoOArmazenamentoRecupera() {
        var armazem = new Armazem();
        armazem.comportamento = r -> CompletableFuture.failedFuture(new TimeoutException("timeout"));
        nova(100, 2, new ConexaoFalsa(armazem));
        for (int i = 0; i < 3; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> fila.falhas() >= 1);
        assertEquals(0, armazem.gravados.size());

        armazem.comportamento = r -> CompletableFuture.completedFuture(null); // o driver terminou de religar

        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> armazem.gravados.size() == 3);
        assertEquals(0, fila.descartados());
    }

    @Test
    void todaTentativaDoMesmoRegistroUsaOMesmoId() {
        // o Cassandra pode ter aplicado a gravação mesmo com o timeout: com o id do registro como chave, regravar é idempotente
        var armazem = new Armazem();
        var ids = new java.util.concurrent.CopyOnWriteArrayList<java.util.UUID>();
        armazem.comportamento = r -> {
            ids.add(((RegistroLog) r).id());
            return ids.size() < 3 ? CompletableFuture.failedFuture(new TimeoutException("aplicou e deu timeout"))
                    : CompletableFuture.completedFuture(null);
        };
        nova(100, 2, new ConexaoFalsa(armazem));
        var registro = Fakes.log("um só");

        fila.oferecer(registro);

        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> armazem.gravados.size() == 1);
        assertEquals(3, ids.size());
        assertEquals(1, ids.stream().distinct().count(), "o id tem de nascer com o registro e ser o mesmo em toda tentativa");
        assertEquals(registro.id(), ids.get(0));
    }

    @Test
    void registrosDistintosTemIdsDistintos() {
        assertTrue(!Fakes.log("a").id().equals(Fakes.log("a").id()));
        assertTrue(!Fakes.auditoria("A").id().equals(Fakes.auditoria("A").id()));
        assertEquals(1, Fakes.log("a").id().version(), "timeuuid (versão 1)");
    }

    @Test
    void depoisDeUmaFalhaAsTentativasEsperamEmVezDeGirarSemParar() throws Exception {
        var armazem = new Armazem();
        var tentativas = new java.util.concurrent.atomic.AtomicInteger();
        armazem.comportamento = r -> {
            tentativas.incrementAndGet();
            return CompletableFuture.failedFuture(new TimeoutException("fora"));
        };
        nova(100, 8, new ConexaoFalsa(armazem));
        for (int i = 0; i < 50; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }

        Thread.sleep(3500);

        assertTrue(tentativas.get() <= 8, "tentativas em 3,5 s: " + tentativas.get()); // 1 s, 2 s...: não um laço apertado
    }

    @Test
    void registroVelhoEDescartadoEnquantoOsNovosSaemPrimeiro() {
        var armazem = new Armazem();
        armazem.comportamento = r -> CompletableFuture.failedFuture(new TimeoutException("fora"));
        fila = new FilaGravadora<>("logs", 100, 2, new ConexaoFalsa(armazem), (a, r) -> a.gravar(r), console::add, Duration.ofSeconds(30),
                Duration.ofSeconds(60), Duration.ofMillis(1500));
        fila.oferecer(Fakes.log("velho"));
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> fila.falhas() >= 1);

        try {
            Thread.sleep(2500); // o Cassandra segue fora por mais que a idade máxima (1,5 s)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        armazem.comportamento = r -> CompletableFuture.completedFuture(null);
        fila.oferecer(Fakes.log("novo"));

        Awaitility.await().atMost(Duration.ofSeconds(15)).until(() -> armazem.gravados.stream().anyMatch(g -> g instanceof RegistroLog l && l.mensagem().equals("novo")));
        assertTrue(armazem.gravados.stream().noneMatch(g -> g instanceof RegistroLog l && l.mensagem().equals("velho")));
        assertTrue(fila.descartados() >= 1);
    }

    @Test
    void armazenamentoQueLancaSincronamenteNaoMataAThread() {
        var armazem = new Armazem();
        armazem.comportamento = r -> {
            throw new IllegalStateException("explodiu");
        };
        nova(100, 2, new ConexaoFalsa(armazem));
        fila.oferecer(Fakes.log("a"));
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> fila.falhas() >= 1);

        armazem.comportamento = r -> CompletableFuture.completedFuture(null);
        fila.oferecer(Fakes.log("b"));

        Awaitility.await().atMost(Duration.ofSeconds(15)).until(() -> armazem.gravados.size() == 2);
    }

    @Test
    void descarteEContadoEAvisadoSemUmaLinhaPorRegistro() {
        var armazem = new Armazem();
        armazem.comportamento = r -> new CompletableFuture<>();
        nova(10, 1, new ConexaoFalsa(armazem));

        for (int i = 0; i < 5000; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }

        assertTrue(fila.descartados() > 4900);
        assertFalse(console.isEmpty(), "o descarte deveria ser avisado no console");
        assertTrue(console.size() <= 2, "avisos: " + console.size());
        assertTrue(console.get(0).contains("logs") && console.get(0).contains("descartad"), console.get(0));
    }

    @Test
    void semConexaoOsRegistrosFicamNaFilaEVoltamAGravarSozinhos() {
        var armazem = new Armazem();
        var conexao = new ConexaoFalsa(null); // Cassandra parado: obter() devolve nulo
        nova(100, 4, conexao);
        for (int i = 0; i < 10; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }
        Awaitility.await().atMost(Duration.ofSeconds(5)).until(() -> conexao.tentativas.get() >= 2);
        assertEquals(0, armazem.gravados.size());
        assertEquals(10, fila.tamanho());

        conexao.armazenamento = armazem; // voltou

        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> armazem.gravados.size() == 10);
    }

    @Test
    void encerrarGravaOQueEstaNaFilaDentroDoPrazo() {
        var armazem = new Armazem();
        nova(1000, 8, new ConexaoFalsa(armazem));
        for (int i = 0; i < 500; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }

        fila.encerrar(System.nanoTime() + Duration.ofSeconds(3).toNanos());

        assertEquals(500, armazem.gravados.size());
    }

    @Test
    void encerrarRespeitaOPrazoMesmoComOArmazenamentoPendurado() {
        var armazem = new Armazem();
        armazem.comportamento = r -> new CompletableFuture<>();
        nova(1000, 8, new ConexaoFalsa(armazem));
        for (int i = 0; i < 100; i++) {
            fila.oferecer(Fakes.log("m" + i));
        }

        long inicio = System.nanoTime();
        fila.encerrar(inicio + Duration.ofMillis(500).toNanos());
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertTrue(ms < 1500, "encerrar levou " + ms + " ms");
        assertTrue(console.stream().anyMatch(l -> l.contains("encerr")), console.toString());
    }

    @Test
    void oferecerNuloOuDepoisDeEncerrarNaoLanca() {
        nova(10, 1, new ConexaoFalsa(new Armazem()));
        assertFalse(fila.oferecer(null));
        fila.encerrar(System.nanoTime() + Duration.ofMillis(100).toNanos());
        assertFalse(fila.oferecer(Fakes.log("tarde")));
    }
}
