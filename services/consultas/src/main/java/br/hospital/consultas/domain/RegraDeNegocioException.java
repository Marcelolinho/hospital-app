package br.hospital.consultas.domain;

/** O pedido está bem formado e o recurso existe, mas a regra de negócio não permite a operação (422). */
public class RegraDeNegocioException extends RuntimeException {
    public RegraDeNegocioException(String mensagem) {
        super(mensagem);
    }
}
