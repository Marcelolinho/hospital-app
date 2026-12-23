package br.hospital.consultas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.consultas.application.EspecialidadeService;
import br.hospital.consultas.application.MedicoService;
import br.hospital.consultas.application.PacienteService;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.Paciente;
import br.hospital.consultas.domain.ReferenciaInvalidaException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** O que o e2e não enxerga: concorrência e ordenação entre páginas, contra um Postgres real. */
@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/teste",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/certs"})
@Testcontainers
class CadastrosIntegracaoTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.12");

    private static final int RODADAS = 30;

    @Autowired EspecialidadeService especialidades;
    @Autowired MedicoService medicos;
    @Autowired PacienteService pacientes;
    @Autowired JdbcClient jdbc;

    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    /** Roda as duas tarefas ao mesmo tempo; devolve o resultado ou a exceção de cada uma. */
    private List<Object> emParalelo(Callable<?> a, Callable<?> b) throws Exception {
        var largada = new CyclicBarrier(2);
        List<Future<Object>> futuros = new ArrayList<>();
        for (Callable<?> tarefa : List.of(a, b)) {
            futuros.add(pool.submit(() -> {
                largada.await();
                try {
                    return tarefa.call();
                } catch (Exception e) {
                    return e;
                }
            }));
        }
        List<Object> resultados = new ArrayList<>();
        for (var f : futuros) {
            resultados.add(f.get());
        }
        return resultados;
    }

    private static String cpf(int n) {
        // CPFs válidos fixos, um por rodada
        int[] d = new int[11];
        String base = String.format("%09d", 100_000_000 + n * 7919);
        for (int i = 0; i < 9; i++) {
            d[i] = base.charAt(i) - '0';
        }
        d[9] = dv(d, 9);
        d[10] = dv(d, 10);
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }

    private static int dv(int[] d, int n) {
        int soma = 0;
        for (int i = 0; i < n; i++) {
            soma += d[i] * (n + 1 - i);
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }

    @Test
    void doisCadastrosSimultaneosComOMesmoCpfDaoUmCriadoEUmConflito() throws Exception {
        for (int n = 0; n < RODADAS; n++) {
            String cpf = cpf(n);
            var r = emParalelo(
                    () -> pacientes.criar(UUID.randomUUID().toString(), "Ana", cpf, "+5511999990000"),
                    () -> pacientes.criar(UUID.randomUUID().toString(), "Bia", cpf, "+5511999990001"));

            assertEquals(1, r.stream().filter(Paciente.class::isInstance).count(), "rodada " + n + ": " + r);
            assertEquals(1, r.stream().filter(ConflitoException.class::isInstance).count(), "rodada " + n + ": " + r);
        }
    }

    @Test
    void excluirEspecialidadeEVincularMedicoNuncaDeixamMedicoAtivoEmEspecialidadeExcluida() throws Exception {
        for (int n = 0; n < RODADAS; n++) {
            var esp = especialidades.criar("Esp " + UUID.randomUUID());
            var r = emParalelo(
                    () -> {
                        especialidades.excluir(esp.id());
                        return "excluida";
                    },
                    () -> medicos.criar("Dr " + UUID.randomUUID(), "%06d/SP".formatted((int) (Math.random() * 1_000_000)),
                            esp.id(), UUID.randomUUID()));

            // cada resultado é um sucesso ou uma recusa de negócio; nunca erro de banco
            for (Object o : r) {
                assertTrue(!(o instanceof Exception) || o instanceof ConflitoException
                        || o instanceof ReferenciaInvalidaException || o instanceof NaoEncontradoException,
                        "rodada " + n + ": " + o);
            }
            long orfaos = jdbc.sql("""
                    select count(*) from consultas.medico m join consultas.especialidade e on e.id = m.especialidade_id
                    where m.ativo and not e.ativo""").query(Long.class).single();
            assertEquals(0, orfaos, "rodada " + n + ": médico ativo em especialidade excluída");
        }
    }

    @Test
    void listaDePacientesVemOrdenadaPorNomeEntrePaginas() {
        String prefixo = UUID.randomUUID().toString().substring(0, 8);
        // nomes fora de ordem, com repetição (o desempate por id não pode perder nem duplicar itens entre páginas)
        List<String> nomes = List.of("Carla", "Ana", "Eva", "Bia", "Ana", "Dora", "Bia");
        for (int i = 0; i < nomes.size(); i++) {
            pacientes.criar(prefixo + i, nomes.get(i), cpf(1000 + i), "+5511999990000");
        }
        long total = pacientes.listar(0, 100).totalElements();
        assertTrue(total >= nomes.size());

        List<UUID> ids = new ArrayList<>();
        List<String> vistos = new ArrayList<>();
        int size = 3;
        for (int page = 0; page * size < total; page++) {
            var p = pacientes.listar(page, size);
            assertEquals((total + size - 1) / size, p.totalPages());
            p.content().forEach(x -> {
                ids.add(x.id());
                vistos.add(x.nome());
            });
        }
        assertEquals(total, ids.stream().distinct().count(), "item repetido entre páginas");
        assertEquals(total, ids.size(), "item perdido entre páginas");
        assertEquals(vistos.stream().sorted().toList(), vistos, "fora de ordem de nome entre páginas");
    }
}
