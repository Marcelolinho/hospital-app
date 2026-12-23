package br.hospital.consultas.adapter.in.messaging;

import br.hospital.consultas.adapter.Transitorio;
import java.time.Duration;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import org.apache.kafka.clients.admin.NewTopic;

@Configuration
class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    // Mesmo número de partições nos três: o DLT recebe a mensagem na partição de origem.
    private static final int PARTICOES = 3;

    @Bean
    NewTopic comandos() {
        return TopicBuilder.name(Topicos.COMANDOS).partitions(PARTICOES).replicas(1).build();
    }

    @Bean
    NewTopic eventos() {
        return TopicBuilder.name(Topicos.EVENTOS).partitions(PARTICOES).replicas(1).build();
    }

    @Bean
    NewTopic comandosDlt() {
        return TopicBuilder.name(Topicos.COMANDOS_DLT).partitions(PARTICOES).replicas(1).build();
    }

    /**
     * Infraestrutura fora do ar (banco sem conexão, timeout, deadlock) não é defeito da mensagem: tenta de novo, com
     * espera crescente até o teto, até a infraestrutura voltar. A partição fica parada de propósito, porque as
     * mensagens seguintes falhariam igual. Mensagem ilegível vai direto ao DLT; erro não transitório, depois de 2 novas
     * tentativas.
     */
    @Bean
    CommonErrorHandler erros(KafkaOperations<Object, Object> template,
                             @Value("${app.consumer.espera-inicial}") Duration esperaInicial,
                             @Value("${app.consumer.espera-maxima}") Duration esperaMaxima) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (registro, e) -> new TopicPartition(Topicos.COMANDOS_DLT, registro.partition()));
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000, 2));
        handler.setBackOffFunction((registro, e) -> Transitorio.e(e) ? infinito(esperaInicial, esperaMaxima) : null);
        handler.setResetStateOnExceptionChange(false); // o banco caído alterna de exceção; a espera não pode recomeçar
        handler.addNotRetryableExceptions(ComandoIlegivelException.class);
        // o log padrão do handler traz stack trace e o registro; este traz só onde, qual tentativa e a classe do erro
        handler.setLogLevel(KafkaException.Level.DEBUG);
        handler.setRetryListeners(new RetryListener() {
            @Override
            public void failedDelivery(ConsumerRecord<?, ?> r, Exception e, int tentativa) {
                log.warn("Comando {}-{}@{} falhou na tentativa {}: {}", r.topic(), r.partition(), r.offset(), tentativa,
                        Transitorio.raiz(e).getClass().getSimpleName());
            }

            @Override
            public void recovered(ConsumerRecord<?, ?> r, Exception e) {
                log.error("Comando {}-{}@{} enviado ao DLT: {}", r.topic(), r.partition(), r.offset(),
                        Transitorio.raiz(e).getClass().getSimpleName());
            }
        });
        return handler;
    }

    private static BackOff infinito(Duration inicial, Duration maxima) {
        var b = new ExponentialBackOff(inicial.toMillis(), 2.0); // maxElapsedTime padrão: sem limite
        b.setMaxInterval(maxima.toMillis());
        return b;
    }
}
