package br.hospital.log;

import java.util.concurrent.CompletionStage;

/** Onde os registros são gravados. As gravações são assíncronas e têm de terminar (com sucesso ou erro) em tempo curto. */
interface Armazenamento {
    CompletionStage<?> gravar(RegistroLog registro);

    CompletionStage<?> gravar(RegistroAuditoria registro);
}
