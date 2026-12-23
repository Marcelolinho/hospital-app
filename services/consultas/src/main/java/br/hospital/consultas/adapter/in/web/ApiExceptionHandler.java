package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.adapter.Transitorio;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.NaoEncontradoException;
import br.hospital.consultas.domain.ReferenciaInvalidaException;
import br.hospital.consultas.domain.RegraDeNegocioException;
import br.hospital.consultas.domain.ValidacaoException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Erros do Spring MVC (JSON malformado, UUID inválido, parâmetro ausente) já saem como ProblemDetail pela classe base. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ValidacaoException.class)
    ProblemDetail validacao(ValidacaoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(NaoEncontradoException.class)
    ProblemDetail naoEncontrado(NaoEncontradoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(ConflitoException.class)
    ProblemDetail conflito(ConflitoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(ReferenciaInvalidaException.class)
    ProblemDetail referenciaInvalida(ReferenciaInvalidaException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler(RegraDeNegocioException.class)
    ProblemDetail regraDeNegocio(RegraDeNegocioException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    /** Só a classe vai para o log: a mensagem de erros de banco pode trazer SQL e valores como o CPF. */
    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception e) {
        if (Transitorio.e(e)) {
            log.warn("Infraestrutura indisponível: {}", Transitorio.raiz(e).getClass().getSimpleName());
            return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "serviço indisponível, tente novamente");
        }
        log.error("Erro inesperado: {}", e.getClass().getName());
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno");
    }
}
