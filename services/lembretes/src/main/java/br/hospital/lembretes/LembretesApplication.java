package br.hospital.lembretes;

import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(LembretesApplication.Lembrete.class)
public class LembretesApplication {

    @ConfigurationProperties("lembrete")
    record Lembrete(Duration intervalo, Duration antecedencia) {
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    TwilioClient twilioClient(@Value("${twilio.base-url}") String baseUrl, @Value("${twilio.account-sid}") String sid,
                              @Value("${twilio.auth-token}") String token, @Value("${twilio.from}") String from,
                              @Value("${twilio.timeout-conexao}") Duration timeoutConexao,
                              @Value("${twilio.timeout-leitura}") Duration timeoutLeitura) {
        return new TwilioClient(baseUrl, sid, token, from, timeoutConexao, timeoutLeitura);
    }

    public static void main(String[] args) {
        SpringApplication.run(LembretesApplication.class, args);
    }
}
