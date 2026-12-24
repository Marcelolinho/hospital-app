package br.hospital.log;

/** Destino dos logs. Nunca bloqueia nem lança. */
public interface LogSink {
    void registrar(RegistroLog registro);
}
