package br.hospital.gateway;

import java.time.Duration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class GatewayApplication {

    /**
     * O resolvedor DNS do Netty (assíncrono, sem bloquear o event loop) guarda o endereço pelo TTL que o DNS do Docker
     * informa (minutos): um serviço recriado, com outro IP, ficava inalcançável até reiniciar o gateway. Com TTL curto o
     * gateway acompanha a troca em poucos segundos.
     */
    @Bean
    HttpClientCustomizer dnsComTtlCurto() {
        return cliente -> cliente.resolver(dns -> dns
                .cacheMaxTimeToLive(Duration.ofSeconds(5))
                .cacheNegativeTimeToLive(Duration.ofSeconds(1)));
    }

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
