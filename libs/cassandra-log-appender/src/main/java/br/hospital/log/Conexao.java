package br.hospital.log;

import java.time.Duration;

/** Acesso ao armazenamento. Só as threads de fundo chamam {@link #obter()}, que pode demorar. */
interface Conexao {

    /** @return o armazenamento, ou nulo se ainda não há conexão (volta a tentar sozinha, com espera crescente) */
    Armazenamento obter();

    void fechar(Duration prazo);
}
