package br.hospital.relatorios;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cache só por TTL. Redis fora do ar vira log (só a classe do erro) e o relatório segue pelo banco. Erro da origem
 * propaga e não é gravado. Guarda só os totais: nunca dado de paciente.
 */
@Component
class RedisCache {

    private static final Logger log = LoggerFactory.getLogger(RedisCache.class);
    /** O Redis é compartilhado com o MS Consultas (consulta:, medicos:, inv:). */
    static final String PREFIXO = "relatorio:";

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;

    RedisCache(StringRedisTemplate redis, JsonMapper json, @Value("${app.cache.ttl}") Duration ttl) {
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
    }

    <T> T lerOuBuscar(String chave, TypeReference<T> tipo, Supplier<T> origem) {
        try {
            String valor = redis.opsForValue().get(chave);
            if (valor != null) {
                return json.readValue(valor, tipo);
            }
        } catch (RuntimeException e) {
            log.warn("Cache indisponível na leitura: {}", e.getClass().getSimpleName());
        }
        T resultado = origem.get();
        try {
            redis.opsForValue().set(chave, json.writeValueAsString(resultado), ttl);
        } catch (RuntimeException e) {
            log.warn("Cache indisponível na escrita: {}", e.getClass().getSimpleName());
        }
        return resultado;
    }
}
