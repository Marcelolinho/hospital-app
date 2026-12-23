package br.hospital.consultas.adapter.out.cache;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cache em JSON. Redis fora do ar não derruba nada: qualquer falha vira log (só a classe da exceção) e o chamador
 * segue pelo banco. Só guarda o que o chamador entrega: nunca CPF nem telefone.
 */
@Component
public class RedisCache {

    private static final Logger log = LoggerFactory.getLogger(RedisCache.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;

    RedisCache(StringRedisTemplate redis, JsonMapper json, @Value("${app.cache.ttl}") Duration ttl) {
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
    }

    /** Lê do cache; no miss, busca na origem e grava, a menos que a origem devolva vazio (404 não é cacheado). */
    <T> Optional<T> lerOuBuscar(String chave, TypeReference<T> tipo, Supplier<Optional<T>> origem) {
        try {
            String valor = redis.opsForValue().get(chave);
            if (valor != null) {
                return Optional.of(json.readValue(valor, tipo));
            }
        } catch (RuntimeException e) {
            falha("leitura", e);
        }
        var encontrado = origem.get();
        encontrado.ifPresent(v -> {
            try {
                redis.opsForValue().set(chave, json.writeValueAsString(v), ttl);
            } catch (RuntimeException e) {
                falha("escrita", e);
            }
        });
        return encontrado;
    }

    /** Remove uma chave exata (DEL direto, sem varrer o Redis), só depois do commit da transação em curso. */
    void removerChaveAposCommit(String chave) {
        aposCommit(() -> {
            try {
                redis.delete(chave);
            } catch (RuntimeException e) {
                falha("remoção", e);
            }
        });
    }

    /** Remove as chaves que casam com o padrão (SCAN), só depois do commit. Só para as listas de médicos. */
    void removerPadraoAposCommit(String padrao) {
        aposCommit(() -> {
            try {
                List<String> chaves = new ArrayList<>();
                try (var cursor = redis.scan(ScanOptions.scanOptions().match(padrao).count(200).build())) {
                    cursor.forEachRemaining(chaves::add);
                }
                if (!chaves.isEmpty()) {
                    redis.delete(chaves);
                }
            } catch (RuntimeException e) {
                falha("remoção", e);
            }
        });
    }

    private static void aposCommit(Runnable acao) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            acao.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                acao.run();
            }
        });
    }

    private static void falha(String operacao, RuntimeException e) {
        log.warn("Cache indisponível na {}: {}", operacao, e.getClass().getSimpleName());
    }
}
