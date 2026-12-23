package br.hospital.consultas.adapter;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;

/** Falha da infraestrutura que passa sozinha (banco fora do ar, timeout, deadlock), ao contrário de um defeito da mensagem ou do código. */
public final class Transitorio {

    private Transitorio() {
    }

    public static boolean e(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof TransientDataAccessException || t instanceof RecoverableDataAccessException
                    || t instanceof DataAccessResourceFailureException || t instanceof CannotCreateTransactionException
                    || t instanceof TransactionSystemException // commit com a conexão caída
                    || t instanceof SQLTransientException || t instanceof SQLRecoverableException
                    || (t instanceof SQLException sql && classeTransitoria(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }

    /** 08 conexão, 40 deadlock e serialização, 53 recursos, 57 desligamento do servidor. */
    private static boolean classeTransitoria(String estado) {
        return estado != null && (estado.startsWith("08") || estado.startsWith("40") || estado.startsWith("53")
                || estado.startsWith("57"));
    }

    public static Throwable raiz(Throwable erro) {
        Throwable t = erro;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t;
    }
}
