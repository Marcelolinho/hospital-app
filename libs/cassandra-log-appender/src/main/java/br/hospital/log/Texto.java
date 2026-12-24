package br.hospital.log;

import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;

final class Texto {

    static final int LIMITE_MENSAGEM = 8 * 1024;
    static final int LIMITE_EXCECAO = 16 * 1024;
    private static final int MAX_CAUSAS = 20;

    private Texto() {
    }

    /** Corta em {@code maxBytes} de UTF-8, nunca no meio de um caractere (nem de um par substituto). */
    static String cortar(String texto, int maxBytes) {
        if (texto == null || texto.length() * 3L <= maxBytes) { // cabe de qualquer jeito
            return texto;
        }
        int bytes = 0;
        int i = 0;
        while (i < texto.length()) {
            int ponto = texto.codePointAt(i);
            int tamanho = ponto < 0x80 ? 1 : ponto < 0x800 ? 2 : ponto < 0x10000 ? 3 : 4;
            if (bytes + tamanho > maxBytes) {
                break;
            }
            bytes += tamanho;
            i += Character.charCount(ponto);
        }
        return texto.substring(0, i);
    }

    /**
     * Classe e linhas, nas causas e nos suprimidos também. Nunca a mensagem da exceção: ela pode trazer dado pessoal
     * (por exemplo o CPF, num erro de unicidade do Postgres).
     */
    static String excecao(IThrowableProxy erro) {
        if (erro == null) {
            return null;
        }
        var sb = new StringBuilder();
        escrever(sb, erro, "", 0);
        return cortar(sb.toString(), LIMITE_EXCECAO);
    }

    private static void escrever(StringBuilder sb, IThrowableProxy erro, String prefixo, int profundidade) {
        if (erro == null || profundidade > MAX_CAUSAS || sb.length() > 2 * LIMITE_EXCECAO) {
            return;
        }
        sb.append(prefixo).append(erro.getClassName()).append('\n');
        StackTraceElementProxy[] pilha = erro.getStackTraceElementProxyArray();
        int comuns = erro.getCommonFrames();
        int fim = pilha == null ? 0 : pilha.length - Math.min(comuns, pilha.length);
        for (int i = 0; i < fim; i++) {
            sb.append('\t').append("at ").append(pilha[i].getSTEAsString()).append('\n');
        }
        if (comuns > 0) {
            sb.append("\t... ").append(comuns).append(" common frames omitted\n");
        }
        for (IThrowableProxy suprimido : erro.getSuppressed() == null ? new IThrowableProxy[0] : erro.getSuppressed()) {
            escrever(sb, suprimido, "Suppressed: ", profundidade + 1);
        }
        escrever(sb, erro.getCause(), "Caused by: ", profundidade + 1);
    }

}
