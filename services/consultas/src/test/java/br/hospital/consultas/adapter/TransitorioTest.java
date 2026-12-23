package br.hospital.consultas.adapter;

import br.hospital.consultas.adapter.in.messaging.ComandoIlegivelException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;

class TransitorioTest {

    private static Exception noListener(Throwable causa) {
        return new ListenerExecutionFailedException("falhou", causa);
    }

    @Test
    void falhaDeInfraestruturaEhTransitoria() {
        assertTrue(Transitorio.e(noListener(new CannotCreateTransactionException("sem conexão"))));
        assertTrue(Transitorio.e(noListener(new CannotGetJdbcConnectionException("sem conexão", new SQLException("x")))));
        assertTrue(Transitorio.e(noListener(new CannotAcquireLockException("deadlock"))));
        assertTrue(Transitorio.e(noListener(new TransactionSystemException("commit falhou"))));
        // conexão que cai no meio da transação: o estado SQL vem do driver, em qualquer ponto da cadeia
        assertTrue(Transitorio.e(noListener(new RuntimeException(new SQLException("fechada", "08006")))));
        assertTrue(Transitorio.e(noListener(new RuntimeException(new SQLException("desligando", "57P01")))));
        assertTrue(Transitorio.e(noListener(new RuntimeException(new SQLException("deadlock", "40P01")))));
    }

    @Test
    void defeitoDaMensagemOuDoDadoNaoEhTransitorio() {
        assertFalse(Transitorio.e(noListener(new ComandoIlegivelException())));
        assertFalse(Transitorio.e(noListener(new IllegalArgumentException("x"))));
        assertFalse(Transitorio.e(noListener(new DuplicateKeyException("x"))));
        assertFalse(Transitorio.e(noListener(new DataIntegrityViolationException("x", new SQLException("x", "23502")))));
    }
}
