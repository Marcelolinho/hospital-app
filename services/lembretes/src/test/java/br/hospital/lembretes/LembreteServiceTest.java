package br.hospital.lembretes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Postgres real, montado como no compose: o init do infra cria o usuário lembretes antes de qualquer tabela, e as
 * migrations do MS Consultas rodam depois, como no Flyway real. Twilio falso em memória e relógio fixo.
 */
class LembreteServiceTest {

    private static final Instant AGORA = Instant.parse("2031-03-10T12:00:00Z");

    static PostgreSQLContainer postgres;
    static JdbcClient dono; // usuário dono do banco: faz o papel do MS Consultas
    static DataSource doLembretes;

    FakeTwilio twilio;
    UUID especialidade;
    Instant agora;
    LembreteService service;

    @BeforeAll
    static void banco() throws Exception {
        postgres = new PostgreSQLContainer("postgres:17.12");
        postgres.start();
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        dono = JdbcClient.create(ds);
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(Path.of("../../infra/postgres/init/01-lembretes.sql")));
            s.execute("alter role lembretes password 'lembretes'");
            for (String m : new String[] {"V1__cadastros.sql", "V2__consulta.sql"}) {
                s.execute(Files.readString(Path.of("../consultas/src/main/resources/db/migration/" + m)));
            }
        }
        doLembretes = new DriverManagerDataSource(postgres.getJdbcUrl(), "lembretes", "lembretes");
        Flyway.configure().dataSource(doLembretes).schemas("lembretes").defaultSchema("lembretes").load().migrate();
    }

    @AfterAll
    static void fim() {
        postgres.stop();
    }

    @BeforeEach
    void preparar() throws Exception {
        for (String t : new String[] {"consultas.consulta", "consultas.paciente", "consultas.medico", "consultas.especialidade",
                "lembretes.lembrete"}) {
            dono.sql("delete from " + t).update();
        }
        especialidade = UUID.randomUUID();
        dono.sql("insert into consultas.especialidade (id, nome) values (:id, 'Cardiologia')").param("id", especialidade).update();
        twilio = new FakeTwilio();
        agora = AGORA;
        service = novoServico(Duration.ofMillis(800));
    }

    @AfterEach
    void limpar() {
        twilio.close();
    }

    private LembreteService novoServico(Duration leitura) {
        Clock relogio = new Clock() {
            @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
            @Override public Clock withZone(ZoneId z) { return this; }
            @Override public Instant instant() { return agora; }
        };
        var cliente = new TwilioClient(twilio.url(), "ACsid", "token", "+15005550006", Duration.ofSeconds(1), leitura);
        return new LembreteService(JdbcClient.create(doLembretes), cliente, relogio,
                new LembretesApplication.Lembrete(Duration.ofSeconds(5), Duration.ofHours(24)));
    }

    private UUID consulta(Instant inicio, String status, String telefone) {
        UUID medico = UUID.randomUUID();
        UUID paciente = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        dono.sql("insert into consultas.medico (id, nome, crm, especialidade_id, keycloak_user_id) values (:id, 'Ana Souza', :crm, :esp, :kc)")
                .param("id", medico).param("crm", "%06d/SP".formatted((int) (Math.random() * 1_000_000))).param("esp", especialidade)
                .param("kc", UUID.randomUUID()).update();
        dono.sql("insert into consultas.paciente (id, sub, nome, cpf, telefone) values (:id, :sub, 'João', :cpf, :tel)")
                .param("id", paciente).param("sub", UUID.randomUUID().toString())
                .param("cpf", "%011d".formatted((long) (Math.random() * 1e11))).param("tel", telefone).update();
        dono.sql("""
                insert into consultas.consulta (id, medico_id, paciente_id, paciente_sub, inicio, status, criada_em)
                values (:id, :m, :p, 'sub', :inicio, :status, now())""")
                .param("id", id).param("m", medico).param("p", paciente)
                .param("inicio", inicio.atOffset(java.time.ZoneOffset.UTC)).param("status", status).update();
        return id;
    }

    private long lembretes() {
        return dono.sql("select count(*) from lembretes.lembrete where enviado_em is not null").query(Long.class).single();
    }

    @Test
    void enviaOTextoEmUtf8ComBasicAuthEGravaOLembrete() {
        consulta(Instant.parse("2031-03-10T17:30:00Z"), "AGENDADA", "+5511911110001"); // 14:30 em São Paulo

        service.executarCiclo();

        var c = twilio.para("+5511911110001");
        assertEquals(1, c.size());
        assertEquals("Lembrete: consulta com Ana Souza (Cardiologia) em 10/03/2031 às 14:30.", c.get(0).body());
        assertEquals("+15005550006", c.get(0).from());
        assertEquals("/2010-04-01/Accounts/ACsid/Messages.json", c.get(0).caminho());
        assertEquals("Basic " + java.util.Base64.getEncoder().encodeToString("ACsid:token".getBytes()), c.get(0).authorization());
        assertEquals(1, lembretes());
    }

    @Test
    void consultaCanceladaOuRejeitadaNaoRecebe() {
        consulta(AGORA.plus(Duration.ofHours(3)), "CANCELADA", "+5511911110002");
        consulta(AGORA.plus(Duration.ofHours(3)), "REJEITADA", "+5511911110003");

        service.executarCiclo();

        assertTrue(twilio.chamadas.isEmpty());
    }

    @Test
    void limitesDaJanela() {
        consulta(AGORA.plus(Duration.ofHours(24)), "AGENDADA", "+5511911110004"); // exatamente 24h: entra
        consulta(AGORA.plus(Duration.ofHours(24)).plusMillis(1), "AGENDADA", "+5511911110005"); // um instante além
        consulta(AGORA, "AGENDADA", "+5511911110006"); // começa agora: já começou
        consulta(AGORA.minusSeconds(1), "AGENDADA", "+5511911110007");
        consulta(AGORA.plusMillis(1), "AGENDADA", "+5511911110008"); // ainda futura

        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110004").size());
        assertEquals(0, twilio.para("+5511911110005").size());
        assertEquals(0, twilio.para("+5511911110006").size());
        assertEquals(0, twilio.para("+5511911110007").size());
        assertEquals(1, twilio.para("+5511911110008").size());
    }

    @Test
    void consultaMarcadaJaDentroDaJanelaRecebeNoCicloSeguinte() {
        service.executarCiclo();
        assertTrue(twilio.chamadas.isEmpty());

        consulta(AGORA.plus(Duration.ofHours(2)), "AGENDADA", "+5511911110009");
        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110009").size());
    }

    @Test
    void lembreteJaGravadoNaoEEnviadoDeNovo() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110010");

        service.executarCiclo();
        service.executarCiclo();
        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110010").size());
        assertEquals(1, lembretes());
    }

    @Test
    void falhaDeUmEnvioNaoImpedeOsDemaisENaoGravaOLembreteDele() {
        consulta(AGORA.plus(Duration.ofHours(2)), "AGENDADA", "+5511911110011"); // falha, e é o primeiro da fila
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110012");
        twilio.comportamento = c -> "+5511911110011".equals(c.to()) ? new FakeTwilio.Resposta(500, 0) : FakeTwilio.Resposta.ok();

        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110011").size());
        assertEquals(1, twilio.para("+5511911110012").size());
        assertEquals(1, lembretes());

        twilio.comportamento = c -> FakeTwilio.Resposta.ok(); // o Twilio volta: o próximo ciclo reenvia só o que falhou
        service.executarCiclo();
        assertEquals(2, twilio.para("+5511911110011").size());
        assertEquals(1, twilio.para("+5511911110012").size());
        assertEquals(2, lembretes());
    }

    @Test
    void erro4xxTambemNaoGravaETentaDeNovo() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110013");
        twilio.comportamento = c -> new FakeTwilio.Resposta(400, 0);

        service.executarCiclo();
        service.executarCiclo();

        assertEquals(2, twilio.para("+5511911110013").size());
        assertEquals(0, lembretes());
    }

    @Test
    void cancelamentoEntreABuscaEOEnvioImpedeOEnvio() {
        UUID primeira = consulta(AGORA.plus(Duration.ofHours(2)), "AGENDADA", "+5511911110014");
        UUID segunda = consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110015");
        // o ADMIN cancela a segunda no meio do ciclo: depois que a lista foi montada e durante o envio da primeira
        twilio.comportamento = c -> {
            dono.sql("update consultas.consulta set status = 'CANCELADA' where id = :id").param("id", segunda).update();
            return FakeTwilio.Resposta.ok();
        };

        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110014").size());
        assertEquals(0, twilio.para("+5511911110015").size());
        assertEquals(1, lembretes());
        assertEquals(primeira, dono.sql("select consulta_id from lembretes.lembrete").query(UUID.class).single());
    }

    @Test
    void usaOTelefoneAtualDoCadastro() {
        UUID id = consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110016");
        dono.sql("update consultas.paciente set telefone = '+5521922220016' where id = (select paciente_id from consultas.consulta where id = :id)")
                .param("id", id).update();

        service.executarCiclo();

        assertEquals(0, twilio.para("+5511911110016").size());
        assertEquals(1, twilio.para("+5521922220016").size());
    }

    @Test
    void timeoutDoTwilioNaoPrendeOCicloNemGravaOLembrete() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110017");
        twilio.comportamento = c -> new FakeTwilio.Resposta(201, 3000); // bem além do timeout de leitura de 800 ms

        long inicio = System.nanoTime();
        service.executarCiclo();
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertTrue(ms < 2500, "o ciclo levou " + ms + " ms");
        assertEquals(0, lembretes());

        twilio.comportamento = c -> FakeTwilio.Resposta.ok();
        service.executarCiclo();
        assertEquals(1, lembretes());
    }

    @Test
    void erroNoCicloNaoMataOAgendador() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110018");
        var semBanco = new LembreteService(JdbcClient.create(new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:1/x", "u", "p")),
                null, Clock.systemUTC(), new LembretesApplication.Lembrete(Duration.ofSeconds(5), Duration.ofHours(24)));

        semBanco.executarCiclo(); // não lança
    }

    private long incertas(String telefone) {
        return dono.sql("select coalesce(max(l.incertas), -1) from lembretes.lembrete l join consultas.consulta c on c.id = l.consulta_id join consultas.paciente p on p.id = c.paciente_id where p.telefone = :t")
                .param("t", telefone).query(Long.class).single();
    }

    private void ciclos(int n) {
        for (int i = 0; i < n; i++) {
            service.executarCiclo();
        }
    }

    @Test
    void twilioQueAceitaEDemoraNaoGeraMaisDeDoisEnvios() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110030");
        twilio.comportamento = c -> new FakeTwilio.Resposta(201, 1500); // aceita, mas responde depois do timeout de leitura (800 ms)

        ciclos(10);

        assertEquals(2, twilio.para("+5511911110030").size(), "o total de envios possivelmente entregues nunca passa de 2");
        assertEquals(2, incertas("+5511911110030"));
        assertEquals(0, lembretes());
    }

    @Test
    void conexaoPerdidaDepoisDoEnvioEIncertaENaoSofreReenvioAutomaticoDoCliente() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110031");
        twilio.comportamento = c -> FakeTwilio.Resposta.cairNoMeio();

        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110031").size(), "o HttpClient não pode reenviar o POST sozinho");
        assertEquals(1, incertas("+5511911110031"));
        ciclos(5);
        assertEquals(2, twilio.para("+5511911110031").size());
    }

    @Test
    void quedaNoMeioDoEnvioContaComoIncerta() {
        UUID id = consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110032");
        // o serviço caiu depois de gravar a tentativa e antes do resultado: fica uma tentativa em aberto
        dono.sql("insert into lembretes.lembrete (consulta_id, incertas, tentativa_em) values (:id, 0, now())").param("id", id).update();

        service.executarCiclo();

        assertEquals(1, twilio.para("+5511911110032").size(), "ainda cabe mais uma tentativa");
        assertEquals(1, lembretes());

        // com uma incerta anterior e outra tentativa em aberto, são duas: encerra sem enviar
        UUID outra = consulta(AGORA.plus(Duration.ofHours(4)), "AGENDADA", "+5511911110033");
        dono.sql("insert into lembretes.lembrete (consulta_id, incertas, tentativa_em) values (:id, 1, now())").param("id", outra).update();
        ciclos(3);
        assertEquals(0, twilio.para("+5511911110033").size());
        assertEquals(2, incertas("+5511911110033"));
    }

    @Test
    void falhaAoGravarATentativaNaoEnvia() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110034");
        dono.sql("revoke insert, update on lembretes.lembrete from lembretes").update();
        try {
            ciclos(3);
        } finally {
            dono.sql("grant insert, update on lembretes.lembrete to lembretes").update();
        }

        assertTrue(twilio.chamadas.isEmpty(), "sem gravar a tentativa, não envia");
    }

    @Test
    void falhaAoGravarOResultadoDepoisDoEnvioNaoPassaDeDoisEnvios() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110035");
        // o resultado (enviado_em preenchido) não grava; a tentativa, sim
        dono.sql("""
                create or replace function public.bloqueia_enviado() returns trigger language plpgsql as
                $$ begin raise exception 'disco cheio'; end $$""").update();
        dono.sql("create trigger bloqueia before insert or update on lembretes.lembrete for each row when (new.enviado_em is not null) execute function public.bloqueia_enviado()").update();
        try {
            ciclos(8);
        } finally {
            dono.sql("drop trigger bloqueia on lembretes.lembrete").update();
        }

        assertEquals(2, twilio.para("+5511911110035").size());
    }

    @Test
    void falhasCertasSeguidasDeSucessoNaoGastamOLimiteDeIncertas() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110036");
        twilio.comportamento = c -> new FakeTwilio.Resposta(201, 1500); // uma incerta
        service.executarCiclo();
        assertEquals(1, incertas("+5511911110036"));

        twilio.comportamento = c -> new FakeTwilio.Resposta(500, 0); // várias falhas certas
        ciclos(6);
        assertEquals(1, incertas("+5511911110036"), "falha certa não conta como incerta");
        assertEquals(7, twilio.para("+5511911110036").size());

        twilio.comportamento = c -> FakeTwilio.Resposta.ok();
        service.executarCiclo();

        assertEquals(1, lembretes());
        assertEquals(8, twilio.para("+5511911110036").size());
    }

    @Test
    void conexaoRecusadaEFalhaCertaETentaTodoCiclo() {
        consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110037");
        var recusado = new TwilioClient("http://127.0.0.1:1", "ACsid", "token", "+15005550006", Duration.ofSeconds(1), Duration.ofSeconds(1));
        var s = new LembreteService(JdbcClient.create(doLembretes), recusado, Clock.fixed(AGORA, ZoneId.of("UTC")),
                new LembretesApplication.Lembrete(Duration.ofSeconds(5), Duration.ofHours(24)));

        for (int i = 0; i < 5; i++) {
            s.executarCiclo();
        }

        assertEquals(0, incertas("+5511911110037"), "conexão recusada não gasta o limite");
        service.executarCiclo(); // o Twilio de verdade volta
        assertEquals(1, lembretes());
    }

    @Test
    void classificacaoDosErrosDeRede() {
        assertTrue(TwilioClient.classificar(new java.net.ConnectException("recusada")) instanceof TwilioClient.FalhaCerta);
        assertTrue(TwilioClient.classificar(new java.net.http.HttpConnectTimeoutException("conexão")) instanceof TwilioClient.FalhaCerta);
        assertTrue(TwilioClient.classificar(new java.io.IOException("x", new java.net.UnknownHostException("h"))) instanceof TwilioClient.FalhaCerta);
        // na dúvida, incerto: timeout de leitura, conexão perdida, EOF
        assertTrue(TwilioClient.classificar(new java.net.http.HttpTimeoutException("leitura")) instanceof TwilioClient.Incerto);
        assertTrue(TwilioClient.classificar(new java.net.SocketException("Connection reset")) instanceof TwilioClient.Incerto);
        assertTrue(TwilioClient.classificar(new java.io.EOFException()) instanceof TwilioClient.Incerto);
        assertTrue(TwilioClient.classificar(new java.io.IOException("outra")) instanceof TwilioClient.Incerto);
    }

    @Test
    void usuarioDoServicoSoLeConsultasEEscreveNoProprioSchema() throws Exception {
        UUID id = consulta(AGORA.plus(Duration.ofHours(3)), "AGENDADA", "+5511911110019");
        try (Connection c = doLembretes.getConnection(); Statement s = c.createStatement()) {
            assertTrue(s.executeQuery("select count(*) from consultas.consulta").next());
            assertTrue(s.executeQuery("select count(*) from consultas.paciente").next());
            for (String sql : new String[] {
                    "update consultas.consulta set status = 'CANCELADA'",
                    "update consultas.paciente set telefone = '+5511999999999'",
                    "delete from consultas.consulta",
                    "insert into consultas.especialidade (id, nome) values (gen_random_uuid(), 'x')",
                    "create table consultas.intruso (id int)",
                    "truncate consultas.consulta"}) {
                var e = assertThrows(SQLException.class, () -> s.execute(sql), sql);
                assertEquals("42501", e.getSQLState(), sql); // permission denied
            }
            s.execute("insert into lembretes.lembrete (consulta_id, enviado_em, twilio_sid) values ('" + id + "', now(), 'x')");
        }
        assertEquals("AGENDADA", dono.sql("select status from consultas.consulta where id = :id").param("id", id)
                .query(String.class).single());
    }

    @Test
    void tabelaCriadaPeloDonoDepoisJaNasceLegivelEMasNaoEscrevivel() throws Exception {
        dono.sql("create table consultas.migration_futura (id int)").update(); // como uma migration futura do MS Consultas
        try (Connection c = doLembretes.getConnection(); Statement s = c.createStatement()) {
            assertTrue(s.executeQuery("select count(*) from consultas.migration_futura").next());
            assertEquals("42501", assertThrows(SQLException.class, () -> s.execute("insert into consultas.migration_futura values (1)")).getSQLState());
        }
        dono.sql("drop table consultas.migration_futura").update();
    }
}
