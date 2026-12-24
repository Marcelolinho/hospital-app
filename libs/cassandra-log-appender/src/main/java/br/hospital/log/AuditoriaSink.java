package br.hospital.log;

/** Destino da auditoria, com fila própria. Nunca bloqueia nem lança. */
public interface AuditoriaSink {
    void registrar(RegistroAuditoria registro);
}
