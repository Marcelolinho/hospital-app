package br.hospital.consultas.adapter.out.cache;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.application.port.out.ConsultaRepositorio;
import br.hospital.consultas.domain.Consulta;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/** Cache de GET /consultas/{id}. Guarda a consulta, não a resposta: a permissão é checada depois, a cada leitura. */
@Component
@Primary
class ConsultaCacheada implements ConsultaRepositorio {

    private final ConsultaRepositorio banco;
    private final RedisCache cache;

    ConsultaCacheada(@org.springframework.beans.factory.annotation.Qualifier("consultaJdbc") ConsultaRepositorio banco,
                     RedisCache cache) {
        this.banco = banco;
        this.cache = cache;
    }

    private static String marcador(UUID id) {
        return "inv:consulta:" + id;
    }

    @Override
    public Optional<Consulta> buscar(UUID id) {
        return cache.lerOuBuscar("consulta:" + id, marcador(id), new TypeReference<>() { }, () -> banco.buscar(id));
    }

    @Override
    public boolean inserir(Consulta c) {
        boolean gravou = banco.inserir(c);
        cache.removerChaveAposCommit("consulta:" + c.id(), marcador(c.id()));
        return gravou;
    }

    @Override
    public void gravarCancelada(Consulta c) {
        banco.gravarCancelada(c);
        cache.removerChaveAposCommit("consulta:" + c.id(), marcador(c.id()));
    }

    @Override
    public Optional<Consulta> buscarParaCancelar(UUID id) {
        return banco.buscarParaCancelar(id);
    }

    @Override
    public boolean pacienteOcupado(UUID pacienteId, Instant inicio) {
        return banco.pacienteOcupado(pacienteId, inicio);
    }

    @Override
    public boolean existe(UUID id) {
        return banco.existe(id);
    }

    @Override
    public boolean medicoOcupado(UUID medicoId, Instant inicio) {
        return banco.medicoOcupado(medicoId, inicio);
    }

    @Override
    public Pagina<Consulta> listar(Ator ator, Instant de, Instant ate, int page, int size) {
        return banco.listar(ator, de, ate, page, size);
    }

    @Override
    public boolean existeAgendadaFuturaDoMedico(UUID medicoId, Instant agora) {
        return banco.existeAgendadaFuturaDoMedico(medicoId, agora);
    }

    @Override
    public boolean existeAgendadaFuturaDoPaciente(UUID pacienteId, Instant agora) {
        return banco.existeAgendadaFuturaDoPaciente(pacienteId, agora);
    }
}
