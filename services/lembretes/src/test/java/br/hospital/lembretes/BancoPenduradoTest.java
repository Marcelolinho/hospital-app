package br.hospital.lembretes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** A aplicação inteira, com o agendador de verdade (ciclo de 1 s) e um Postgres que fica pendurado no meio. */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class BancoPenduradoTest {

    static PostgreSQLContainer postgres;
    static FakeTwilio twilio;
    static JdbcClient dono;

    @BeforeAll
    static void infra() throws Exception {
        postgres = new PostgreSQLContainer("postgres:17.12");
        postgres.start();
        twilio = new FakeTwilio();
        var ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        dono = JdbcClient.create(ds);
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(Path.of("../../infra/postgres/init/01-usuarios.sql")));
            s.execute("alter role lembretes password 'lembretes'");
            for (String m : new String[] {"V1__cadastros.sql", "V2__consulta.sql", "V3__consulta_inicio.sql"}) {
                s.execute(Files.readString(Path.of("../consultas/src/main/resources/db/migration/" + m)));
            }
        }
    }

    @AfterAll
    static void fim() {
        twilio.close();
        postgres.stop();
    }

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", postgres::getJdbcUrl);
        r.add("spring.datasource.username", () -> "lembretes");
        r.add("spring.datasource.password", () -> "lembretes");
        r.add("lembrete.intervalo", () -> "1s");
        r.add("twilio.base-url", () -> twilio.url());
        r.add("twilio.account-sid", () -> "ACsid");
        r.add("twilio.auth-token", () -> "token");
        r.add("twilio.from", () -> "+15005550006");
    }

    @Autowired javax.sql.DataSource dataSource;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void limitesDoDriverVemDoApplicationYml() throws Exception {
        var hikari = dataSource.unwrap(com.zaxxer.hikari.HikariDataSource.class);
        assertEquals("8", String.valueOf(hikari.getDataSourceProperties().get("socketTimeout")));
        assertEquals("5", String.valueOf(hikari.getDataSourceProperties().get("connectTimeout")));
        assertEquals(5, jdbcTemplate.getQueryTimeout());
    }

    private void consulta(String telefone) {
        UUID esp = UUID.randomUUID();
        UUID medico = UUID.randomUUID();
        UUID paciente = UUID.randomUUID();
        dono.sql("insert into consultas.especialidade (id, nome) values (:id, :n)").param("id", esp).param("n", "Esp " + esp).update();
        dono.sql("insert into consultas.medico (id, nome, crm, especialidade_id, keycloak_user_id) values (:id, 'Ana', :crm, :esp, :kc)")
                .param("id", medico).param("crm", "%06d/SP".formatted((int) (Math.random() * 1_000_000))).param("esp", esp)
                .param("kc", UUID.randomUUID()).update();
        dono.sql("insert into consultas.paciente (id, sub, nome, cpf, telefone) values (:id, :sub, 'João', :cpf, :tel)")
                .param("id", paciente).param("sub", UUID.randomUUID().toString())
                .param("cpf", "%011d".formatted((long) (Math.random() * 1e11))).param("tel", telefone).update();
        dono.sql("""
                insert into consultas.consulta (id, medico_id, paciente_id, paciente_sub, inicio, status, criada_em)
                values (:id, :m, :p, 'sub', :inicio, 'AGENDADA', now())""")
                .param("id", UUID.randomUUID()).param("m", medico).param("p", paciente)
                .param("inicio", Instant.now().plus(Duration.ofHours(3)).atOffset(java.time.ZoneOffset.UTC)).update();
    }

    @Test
    void bancoPenduradoNoMeioDoCicloNaoParaOAgendadorEDepoisDaVoltaCadaConsultaRecebeUmSms(CapturedOutput saida) throws Exception {
        var docker = postgres.getDockerClient();
        // deixa o agendador rodar ciclos vazios para ter conexões abertas no pool
        Thread.sleep(2500);
        consulta("+5511911119001");
        consulta("+5511911119002");

        docker.pauseContainerCmd(postgres.getContainerId()).exec();
        try {
            Thread.sleep(14_000); // mais que o socketTimeout (8 s)
            assertTrue(saida.getOut().contains("Ciclo de lembretes falhou"),
                    "o ciclo preso deveria ter falhado com log, e não ficado calado");
        } finally {
            docker.unpauseContainerCmd(postgres.getContainerId()).exec();
        }

        Awaitility.await().atMost(Duration.ofSeconds(60)).until(() ->
                twilio.para("+5511911119001").size() >= 1 && twilio.para("+5511911119002").size() >= 1);
        Thread.sleep(4000); // mais ciclos: nenhum reenvio
        assertEquals(1, twilio.para("+5511911119001").size());
        assertEquals(1, twilio.para("+5511911119002").size());
        assertTrue(!saida.getAll().contains("+5511911119001"), "telefone no log");
    }
}
