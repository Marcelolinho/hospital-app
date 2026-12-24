package br.hospital.consultas;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Postgres, Kafka e Redis reais, subidos uma vez por JVM e compartilhados pelas classes de teste. */
@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/teste",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/certs",
        "spring.kafka.consumer.properties.metadata.max.age.ms=1000",
        "spring.datasource.hikari.connection-timeout=1000",
        "app.consumer.espera-inicial=200ms",
        "app.consumer.espera-maxima=1s"})
@org.springframework.context.annotation.Import({RelogioDeTeste.class, GravadorDeAuditoria.class})
abstract class IntegracaoBase {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.12");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.6.10-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        KAFKA.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }
}
