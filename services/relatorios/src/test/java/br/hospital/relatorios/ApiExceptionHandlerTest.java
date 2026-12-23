package br.hospital.relatorios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void bancoForaDoArEConsultaLentaSao503() {
        assertEquals(503, handler.inesperado(new CannotGetJdbcConnectionException("x", new SQLException("x", "08001"))).getStatus());
        assertEquals(503, handler.inesperado(new QueryTimeoutException("lenta")).getStatus());
        assertEquals(503, handler.inesperado(new RuntimeException(new SQLException("cancelada", "57014"))).getStatus());
    }

    @Test
    void erroQueNaoEDeInfraestruturaEPeriodoInvalido() {
        var erro = handler.inesperado(new IllegalStateException("bug"));
        assertEquals(500, erro.getStatus());
        assertEquals("Erro interno", erro.getDetail());
        assertEquals(400, handler.periodoInvalido(new PeriodoInvalidoException("x")).getStatus());
    }
}
