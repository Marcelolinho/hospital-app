package br.hospital.consultas;

import br.hospital.log.AuditoriaSink;
import br.hospital.log.RegistroAuditoria;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Primary;

/** Guarda o que o adaptador de saída registraria no Cassandra. */
@TestComponent
@Primary
public class GravadorDeAuditoria implements AuditoriaSink {

    private final List<RegistroAuditoria> registros = new CopyOnWriteArrayList<>();

    @Override
    public void registrar(RegistroAuditoria registro) {
        registros.add(registro);
    }

    List<RegistroAuditoria> do_(UUID recursoId) {
        return registros.stream().filter(r -> recursoId.equals(r.recursoId())).toList();
    }

    int total() {
        return registros.size();
    }
}
