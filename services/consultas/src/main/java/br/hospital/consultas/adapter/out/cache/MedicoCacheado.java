package br.hospital.consultas.adapter.out.cache;

import br.hospital.consultas.application.port.out.MedicoRepositorio;
import br.hospital.consultas.domain.Medico;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/** Cache de GET /medicos. Qualquer escrita em médico remove todas as listas, depois do commit. */
@Component
@Primary
class MedicoCacheado implements MedicoRepositorio {

    static final String LISTAS = "medicos:*";
    static final String MARCADOR = "inv:medicos";

    private final MedicoRepositorio banco;
    private final RedisCache cache;

    MedicoCacheado(@Qualifier("medicoJdbc") MedicoRepositorio banco, RedisCache cache) {
        this.banco = banco;
        this.cache = cache;
    }

    @Override
    public List<Medico> listar(UUID especialidadeId) {
        String chave = "medicos:" + (especialidadeId == null ? "todos" : especialidadeId);
        return cache.lerOuBuscar(chave, MARCADOR, new TypeReference<List<Medico>>() { }, () -> Optional.of(banco.listar(especialidadeId)))
                .orElseThrow();
    }

    @Override
    public void inserir(Medico m) {
        banco.inserir(m);
        cache.removerPadraoAposCommit(LISTAS, MARCADOR);
    }

    @Override
    public boolean atualizar(Medico m) {
        boolean r = banco.atualizar(m);
        cache.removerPadraoAposCommit(LISTAS, MARCADOR);
        return r;
    }

    @Override
    public boolean desativar(UUID id) {
        boolean r = banco.desativar(id);
        cache.removerPadraoAposCommit(LISTAS, MARCADOR);
        return r;
    }

    @Override
    public Optional<Medico> buscar(UUID id) {
        return banco.buscar(id);
    }

    @Override
    public Optional<Medico> buscarParaExcluir(UUID id) {
        return banco.buscarParaExcluir(id);
    }

    @Override
    public Optional<Boolean> ativoParaAgendar(UUID id) {
        return banco.ativoParaAgendar(id);
    }

    @Override
    public Optional<UUID> idPorKeycloakUser(String sub) {
        return banco.idPorKeycloakUser(sub);
    }

    @Override
    public boolean existeAtivoNaEspecialidade(UUID especialidadeId) {
        return banco.existeAtivoNaEspecialidade(especialidadeId);
    }
}
