package br.hospital.consultas.domain;

final class Validacao {

    private Validacao() {
    }

    /** As mensagens nomeiam o campo, nunca o valor: CPF e telefone não podem vazar em erros ou logs. */
    static String naoVazio(String valor, String campo) {
        if (valor == null || valor.isBlank()) {
            throw new ValidacaoException(campo + " é obrigatório");
        }
        return valor;
    }

    static void exigir(boolean ok, String mensagem) {
        if (!ok) {
            throw new ValidacaoException(mensagem);
        }
    }
}
