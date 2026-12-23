package br.hospital.consultas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.application.ComandoAgendar;
import br.hospital.consultas.application.ConsultaService;
import br.hospital.consultas.application.EspecialidadeService;
import br.hospital.consultas.application.MedicoService;
import br.hospital.consultas.application.PacienteService;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.Especialidade;
import br.hospital.consultas.domain.Medico;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.Paciente;
import br.hospital.consultas.domain.Papel;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;

/** O que o e2e não enxerga: concorrência, mensagem repetida, DLT e cache. Postgres, Kafka e Redis reais. */
class ConsultasIntegracaoTest extends IntegracaoBase {

    private static final int RODADAS = 20;

    @Autowired ConsultaService consultas;
    @Autowired MedicoService medicos;
    @Autowired PacienteService pacientes;
    @Autowired EspecialidadeService especialidades;
    @Autowired JdbcClient jdbc;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired StringRedisTemplate redis;

    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    private Medico novoMedico() {
        var e = especialidades.criar("Esp " + UUID.randomUUID());
        return medicos.criar("Dr " + UUID.randomUUID(), "%06d/SP".formatted(ThreadLocalRandom.current().nextInt(1_000_000)),
                e.id(), UUID.randomUUID());
    }

    private Paciente novoPaciente() {
        long n = ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L);
        return pacientes.criar(UUID.randomUUID().toString(), "Paciente", cpf(n), "+5511999990000");
    }

    private static String cpf(long base) {
        int[] d = new int[11];
        String b = "%09d".formatted(base);
        for (int i = 0; i < 9; i++) {
            d[i] = b.charAt(i) - '0';
        }
        for (int n = 9; n <= 10; n++) {
            int soma = 0;
            for (int i = 0; i < n; i++) {
                soma += d[i] * (n + 1 - i);
            }
            d[n] = soma % 11 < 2 ? 0 : 11 - soma % 11;
        }
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }

    /** Horário futuro e único: um dia sorteado entre 2100 e 2999, às 10:00 de São Paulo. */
    private static Instant slot() {
        var dia = ZonedDateTime.of(2100 + ThreadLocalRandom.current().nextInt(900), 1 + ThreadLocalRandom.current().nextInt(12),
                1 + ThreadLocalRandom.current().nextInt(28), 10, 0, 0, 0, br.hospital.consultas.domain.Horario.FUSO);
        return dia.toInstant();
    }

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
        List<Object> r = new ArrayList<>();
        for (var f : futuros) {
            r.add(f.get());
        }
        return r;
    }

    private Map<String, Object> linha(UUID id) {
        return jdbc.sql("select status, motivo, paciente_id from consultas.consulta where id = :id").param("id", id)
                .query().singleRow();
    }

    @Test
    void doisComandosNoMesmoSlotDeUmMedicoDaoUmaAgendadaEUmaRejeitada() throws Exception {
        for (int n = 0; n < RODADAS; n++) {
            var medico = novoMedico();
            var p1 = novoPaciente();
            var p2 = novoPaciente();
            var inicio = slot();
            var c1 = new ComandoAgendar(UUID.randomUUID(), medico.id(), p1.sub(), inicio);
            var c2 = new ComandoAgendar(UUID.randomUUID(), medico.id(), p2.sub(), inicio);

            emParalelo(() -> { consultas.processar(c1); return 1; }, () -> { consultas.processar(c2); return 1; });

            var status = List.of(linha(c1.id()), linha(c2.id()));
            assertEquals(1, status.stream().filter(l -> "AGENDADA".equals(l.get("status"))).count(), "rodada " + n + ": " + status);
            var rejeitada = status.stream().filter(l -> "REJEITADA".equals(l.get("status"))).toList();
            assertEquals(1, rejeitada.size(), "rodada " + n + ": " + status);
            assertEquals("MEDICO_OCUPADO", rejeitada.get(0).get("motivo"), "rodada " + n);
        }
    }

    @Test
    void doisComandosNoMesmoSlotDeUmPacienteDaoPacienteOcupado() throws Exception {
        for (int n = 0; n < RODADAS; n++) {
            var paciente = novoPaciente();
            var inicio = slot();
            var c1 = new ComandoAgendar(UUID.randomUUID(), novoMedico().id(), paciente.sub(), inicio);
            var c2 = new ComandoAgendar(UUID.randomUUID(), novoMedico().id(), paciente.sub(), inicio);

            emParalelo(() -> { consultas.processar(c1); return 1; }, () -> { consultas.processar(c2); return 1; });

            var status = List.of(linha(c1.id()), linha(c2.id()));
            assertEquals(1, status.stream().filter(l -> "AGENDADA".equals(l.get("status"))).count(), "rodada " + n + ": " + status);
            assertEquals(1, status.stream().filter(l -> "PACIENTE_OCUPADO".equals(l.get("motivo"))).count(), "rodada " + n + ": " + status);
        }
    }

    @Test
    void comandoRepetidoEIgnorado() {
        var medico = novoMedico();
        var paciente = novoPaciente();
        var c = new ComandoAgendar(UUID.randomUUID(), medico.id(), paciente.sub(), slot());

        consultas.processar(c);
        consultas.processar(c);
        // mesmo id, mas agora o horário estaria ocupado pela própria consulta: não pode virar REJEITADA
        consultas.processar(new ComandoAgendar(c.id(), medico.id(), paciente.sub(), c.inicio()));

        assertEquals(1, jdbc.sql("select count(*) from consultas.consulta where id = :id").param("id", c.id())
                .query(Long.class).single());
        assertEquals("AGENDADA", linha(c.id()).get("status"));
    }

    @Test
    void agendarEExcluirMedicoNuncaDeixamAgendadaFuturaDeMedicoExcluido() throws Exception {
        for (int n = 0; n < RODADAS; n++) {
            var medico = novoMedico();
            var paciente = novoPaciente();
            var c = new ComandoAgendar(UUID.randomUUID(), medico.id(), paciente.sub(), slot());

            var r = emParalelo(() -> { consultas.processar(c); return 1; }, () -> { medicos.excluir(medico.id()); return 1; });

            for (Object o : r) {
                assertTrue(!(o instanceof Exception) || o instanceof ConflitoException, "rodada " + n + ": " + o);
            }
            var l = linha(c.id());
            if ("AGENDADA".equals(l.get("status"))) {
                assertTrue(r.stream().anyMatch(ConflitoException.class::isInstance), "rodada " + n + ": médico excluído com AGENDADA");
            } else {
                assertEquals("MEDICO_INATIVO", l.get("motivo"), "rodada " + n);
            }
            long orfas = jdbc.sql("""
                    select count(*) from consultas.consulta c join consultas.medico m on m.id = c.medico_id
                    where c.status = 'AGENDADA' and c.inicio > now() and not m.ativo""").query(Long.class).single();
            assertEquals(0, orfas, "rodada " + n);
        }
    }

    @Test
    void agendarEExcluirPacienteNuncaDeixamAgendadaFuturaDePacienteExcluido() throws Exception {
        for (int n = 0; n < RODADAS; n++) {
            var medico = novoMedico();
            var paciente = novoPaciente();
            var c = new ComandoAgendar(UUID.randomUUID(), medico.id(), paciente.sub(), slot());

            var r = emParalelo(() -> { consultas.processar(c); return 1; }, () -> { pacientes.excluir(paciente.id()); return 1; });

            for (Object o : r) {
                assertTrue(!(o instanceof Exception) || o instanceof ConflitoException, "rodada " + n + ": " + o);
            }
            long orfas = jdbc.sql("""
                    select count(*) from consultas.consulta c join consultas.paciente p on p.id = c.paciente_id
                    where c.status = 'AGENDADA' and c.inicio > now() and not p.ativo""").query(Long.class).single();
            assertEquals(0, orfas, "rodada " + n);
        }
    }

    @Test
    void mensagemIlegivelVaiParaODltEASeguinteEProcessada() throws Exception {
        var medico = novoMedico();
        var paciente = novoPaciente();
        String lixo = "isto não é json " + UUID.randomUUID();
        var valido = new ComandoAgendar(UUID.randomUUID(), medico.id(), paciente.sub(), slot());

        kafka.send("consultas.comandos", UUID.randomUUID().toString(), lixo).get();
        kafka.send("consultas.comandos", valido.id().toString(), """
                {"id":"%s","medicoId":"%s","pacienteSub":"%s","inicio":"%s","solicitadoEm":"%s"}"""
                .formatted(valido.id(), valido.medicoId(), valido.pacienteSub(),
                        valido.inicio().atZone(br.hospital.consultas.domain.Horario.FUSO).toOffsetDateTime(), Instant.now())).get();

        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> jdbc
                .sql("select count(*) from consultas.consulta where id = :id").param("id", valido.id()).query(Long.class).single() == 1);
        assertEquals("AGENDADA", linha(valido.id()).get("status"));

        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "teste-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (var consumidor = new KafkaConsumer<String, String>(props)) {
            consumidor.subscribe(List.of("consultas.comandos.dlt"));
            Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> {
                for (var r : consumidor.poll(Duration.ofMillis(500))) {
                    if (lixo.equals(r.value())) {
                        return true;
                    }
                }
                return false;
            });
        }
    }

    @Test
    void consultaNaoEncontradaNaoEhCacheadaEAGravacaoRemoveAChave() {
        var medico = novoMedico();
        var paciente = novoPaciente();
        var c = new ComandoAgendar(UUID.randomUUID(), medico.id(), paciente.sub(), slot());
        var admin = new Ator("admin", Papel.ADMIN);
        String chave = "consulta:" + c.id();

        assertThrows(NaoEncontradoException.class, () -> consultas.buscar(c.id(), admin));
        assertFalse(redis.hasKey(chave), "404 não pode ser cacheado");

        redis.opsForValue().set(chave, "velho"); // entrada obsoleta que a gravação deve remover
        consultas.processar(c);
        assertFalse(redis.hasKey(chave), "gravar a consulta deveria remover a chave");

        assertEquals(c.id(), consultas.buscar(c.id(), admin).id());
        assertTrue(redis.hasKey(chave));
        String valor = redis.opsForValue().get(chave);
        assertFalse(valor.contains(paciente.cpf()) || valor.contains(paciente.telefone()), "CPF e telefone não vão ao Redis");
    }

    @Test
    void permissaoEChecadaDepoisDeLerOCache() {
        var paciente = novoPaciente();
        var c = new ComandoAgendar(UUID.randomUUID(), novoMedico().id(), paciente.sub(), slot());
        consultas.processar(c);

        consultas.buscar(c.id(), new Ator(paciente.sub(), Papel.PACIENTE)); // aquece o cache
        assertTrue(redis.hasKey("consulta:" + c.id()));

        assertThrows(NaoEncontradoException.class, () -> consultas.buscar(c.id(), new Ator("outro", Papel.PACIENTE)));
    }

    @Test
    void listasDeMedicosSaoRemovidasPorEscritaEmMedicoOuEspecialidade() {
        Especialidade e = especialidades.criar("Esp " + UUID.randomUUID());
        String chave = "medicos:" + e.id();

        assertTrue(medicos.listar(e.id()).isEmpty());
        assertTrue(redis.hasKey(chave));

        var m = medicos.criar("Dr " + UUID.randomUUID(), "%06d/RJ".formatted(ThreadLocalRandom.current().nextInt(1_000_000)),
                e.id(), UUID.randomUUID());
        assertFalse(redis.hasKey(chave), "criar médico deveria remover as listas");
        assertEquals(1, medicos.listar(e.id()).size());

        String novo = "Esp renomeada " + UUID.randomUUID();
        especialidades.renomear(e.id(), novo);
        assertFalse(redis.hasKey(chave), "renomear a especialidade deveria remover as listas");
        assertEquals(novo, medicos.listar(e.id()).get(0).especialidade().nome());

        medicos.atualizar(m.id(), "Dr Novo", e.id());
        assertFalse(redis.hasKey(chave));
        assertEquals("Dr Novo", medicos.listar(e.id()).get(0).nome());

        medicos.excluir(m.id());
        assertFalse(redis.hasKey(chave));
        assertTrue(medicos.listar(e.id()).isEmpty());
    }

    @Test
    void leituraSegueSemRedis() {
        var paciente = novoPaciente();
        var c = new ComandoAgendar(UUID.randomUUID(), novoMedico().id(), paciente.sub(), slot());
        consultas.processar(c);
        var esp = especialidades.criar("Esp " + UUID.randomUUID());

        var docker = REDIS.getDockerClient();
        docker.pauseContainerCmd(REDIS.getContainerId()).exec(); // a conexão fica pendurada: pior que recusada
        try {
            assertEquals(c.id(), consultas.buscar(c.id(), new Ator(paciente.sub(), Papel.PACIENTE)).id());
            assertTrue(medicos.listar(esp.id()).isEmpty());
            medicos.criar("Dr " + UUID.randomUUID(), "%06d/MG".formatted(ThreadLocalRandom.current().nextInt(1_000_000)),
                    esp.id(), UUID.randomUUID()); // escrita com evict falhando também segue
            assertEquals(1, medicos.listar(esp.id()).size());
        } finally {
            docker.unpauseContainerCmd(REDIS.getContainerId()).exec();
        }
    }

    @Test
    void bancoForaDoArPorMaisTempoQueAsTentativasNaoMandaOComandoAoDlt() throws Exception {
        var medico = novoMedico();
        var paciente = novoPaciente();
        var c = new ComandoAgendar(UUID.randomUUID(), medico.id(), paciente.sub(), slot());
        var docker = POSTGRES.getDockerClient();

        // Só pausar o container não basta: as conexões do pool continuam abertas e a consulta fica pendurada em vez de
        // falhar. Derruba as conexões e depois pausa, como num banco que caiu: reconectar passa a falhar.
        jdbc.sql("select pg_terminate_backend(pid) from pg_stat_activity where pid <> pg_backend_pid() and datname = current_database()")
                .query().listOfRows();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            Thread.sleep(1000);
            enviar(c);
            Thread.sleep(10_000); // bem mais que as 3 tentativas de antes (1 s de espera cada, 1 s de conexão)
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }

        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() -> jdbc
                .sql("select count(*) from consultas.consulta where id = :id").param("id", c.id()).query(Long.class).single() == 1);
        assertEquals("AGENDADA", linha(c.id()).get("status"));
        assertFalse(noDlt(c.id().toString(), Duration.ofSeconds(5)), "o comando não podia ir ao DLT");
    }

    private void enviar(ComandoAgendar c) throws Exception {
        kafka.send("consultas.comandos", c.id().toString(), """
                {"id":"%s","medicoId":"%s","pacienteSub":"%s","inicio":"%s","solicitadoEm":"%s"}"""
                .formatted(c.id(), c.medicoId(), c.pacienteSub(),
                        c.inicio().atZone(br.hospital.consultas.domain.Horario.FUSO).toOffsetDateTime(), Instant.now())).get();
    }

    /** Lê o DLT desde o início durante um tempo e diz se alguma mensagem contém o texto. */
    private boolean noDlt(String texto, Duration quanto) {
        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "teste-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (var consumidor = new KafkaConsumer<String, String>(props)) {
            consumidor.subscribe(List.of("consultas.comandos.dlt"));
            long fim = System.nanoTime() + quanto.toNanos();
            while (System.nanoTime() < fim) {
                for (var r : consumidor.poll(Duration.ofMillis(500))) {
                    if (r.value() != null && r.value().contains(texto)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
