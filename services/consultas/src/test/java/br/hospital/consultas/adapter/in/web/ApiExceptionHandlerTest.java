package br.hospital.consultas.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void bancoForaDoArEh503EmProblemDetail() {
        var r = handler.inesperado(new CannotCreateTransactionException("sem conexão",
                new CannotGetJdbcConnectionException("sem conexão", new SQLException("x", "08001"))));

        assertEquals(503, r.getStatus());
        assertEquals("Service Unavailable", r.getTitle());
    }

    @Test
    void erroQueNaoEDeInfraestruturaContinua500() {
        var r = handler.inesperado(new IllegalStateException("bug"));

        assertEquals(500, r.getStatus());
        assertEquals("Erro interno", r.getDetail());
    }
}
