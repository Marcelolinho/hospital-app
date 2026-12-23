package br.hospital.consultas.adapter.out.cache;

import br.hospital.consultas.application.port.out.EspecialidadeRepositorio;
import br.hospital.consultas.domain.Especialidade;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** A lista de médicos embute o nome da especialidade: renomear ou excluir remove as listas, depois do commit. */
@Component
@Primary
class EspecialidadeCacheada implements EspecialidadeRepositorio {

    private final EspecialidadeRepositorio banco;
    private final RedisCache cache;

    EspecialidadeCacheada(@Qualifier("especialidadeJdbc") EspecialidadeRepositorio banco, RedisCache cache) {
        this.banco = banco;
        this.cache = cache;
    }

    @Override
    public boolean renomear(Especialidade e) {
        boolean r = banco.renomear(e);
        cache.removerPadraoAposCommit(MedicoCacheado.LISTAS, MedicoCacheado.MARCADOR);
        return r;
    }

    @Override
    public void desativar(UUID id) {
        banco.desativar(id);
        cache.removerPadraoAposCommit(MedicoCacheado.LISTAS, MedicoCacheado.MARCADOR);
    }

    @Override
    public void inserir(Especialidade e) {
        banco.inserir(e);
    }

    @Override
    public List<Especialidade> listar() {
        return banco.listar();
    }

    @Override
    public Optional<Especialidade> buscarParaExcluir(UUID id) {
        return banco.buscarParaExcluir(id);
    }

    @Override
    public Optional<Especialidade> buscarParaVincular(UUID id) {
        return banco.buscarParaVincular(id);
    }
}
