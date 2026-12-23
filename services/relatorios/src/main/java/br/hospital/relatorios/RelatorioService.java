package br.hospital.relatorios;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;

@Service
class RelatorioService {

    record PorStatus(String de, String ate, Map<String, Long> totais) {
    }

    record PorMedico(String de, String ate, List<RelatorioRepositorio.ItemMedico> medicos) {
    }

    private final RelatorioRepositorio repositorio;
    private final RedisCache cache;

    RelatorioService(RelatorioRepositorio repositorio, RedisCache cache) {
        this.repositorio = repositorio;
        this.cache = cache;
    }

    PorStatus porStatus(Periodo p) {
        return cache.lerOuBuscar(chave("consultas-por-status", p), new TypeReference<PorStatus>() { },
                () -> new PorStatus(p.de().toString(), p.ate().toString(), repositorio.porStatus(p)));
    }

    PorMedico porMedico(Periodo p) {
        return cache.lerOuBuscar(chave("consultas-por-medico", p), new TypeReference<PorMedico>() { },
                () -> new PorMedico(p.de().toString(), p.ate().toString(), repositorio.porMedico(p)));
    }

    /** Tipo, de e ate em UTC: o mesmo período com offsets diferentes é a mesma chave. */
    static String chave(String tipo, Periodo p) {
        return RedisCache.PREFIXO + tipo + ":" + p.de() + ":" + p.ate();
    }
}
