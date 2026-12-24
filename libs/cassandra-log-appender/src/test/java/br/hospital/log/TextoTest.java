package br.hospital.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.spi.ThrowableProxy;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TextoTest {

    @Test
    void textoCurtoOuNuloPassaIntacto() {
        assertEquals("abc", Texto.cortar("abc", 8));
        assertNull(Texto.cortar(null, 8));
    }

    @Test
    void cortaEmBytesUtf8SemQuebrarCaractere() {
        String s = "é".repeat(10); // 2 bytes cada
        String cortado = Texto.cortar(s, 5);

        assertEquals("éé", cortado); // 4 bytes: o 3º 'é' não cabe inteiro
        assertTrue(cortado.getBytes(StandardCharsets.UTF_8).length <= 5);
    }

    @Test
    void naoQuebraParSubstituto() {
        String s = "a" + "😀".repeat(4); // 😀 tem 4 bytes em UTF-8 e 2 chars em UTF-16
        String cortado = Texto.cortar(s, 6);

        assertEquals("a😀", cortado);
        assertFalse(cortado.chars().anyMatch(c -> Character.isLowSurrogate((char) c) && cortado.indexOf(c) == 0));
        assertEquals(cortado, new String(cortado.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }

    @Test
    void limiteDeMensagemDe8KbEDePilhaDe16Kb() {
        assertEquals(8 * 1024, Texto.cortar("x".repeat(100_000), Texto.LIMITE_MENSAGEM).length());
        assertEquals(16 * 1024, Texto.cortar("x".repeat(100_000), Texto.LIMITE_EXCECAO).length());
    }

    @Test
    void excecaoTemClasseELinhasMasNuncaAMensagem() {
        var causa = new IllegalStateException("causa com CPF 529.982.247-25");
        var suprimida = new RuntimeException("suprimida com telefone +5511999990000");
        var erro = new IllegalArgumentException("duplicate key (cpf)=(52998224725)", causa);
        erro.addSuppressed(suprimida);

        String texto = Texto.excecao(new ThrowableProxy(erro));

        assertTrue(texto.startsWith("java.lang.IllegalArgumentException\n\tat "), texto);
        assertTrue(texto.contains("Caused by: java.lang.IllegalStateException\n\tat "), texto);
        assertTrue(texto.contains("Suppressed: java.lang.RuntimeException\n\tat "), texto);
        assertTrue(texto.contains("TextoTest.excecaoTemClasseELinhasMasNuncaAMensagem"), texto);
        for (String proibido : new String[] {"52998224725", "529.982.247-25", "5511999990000", "duplicate key", "causa com", "suprimida com"}) {
            assertFalse(texto.contains(proibido), proibido + " vazou: " + texto);
        }
    }

    @Test
    void semExcecaoDevolveNulo() {
        assertNull(Texto.excecao(null));
    }

    @Test
    void pilhaGiganteFicaLimitada() {
        Throwable erro = new RuntimeException();
        for (int i = 0; i < 200; i++) {
            erro = new RuntimeException(erro);
        }

        String texto = Texto.excecao(new ThrowableProxy(erro));

        assertTrue(texto.getBytes(StandardCharsets.UTF_8).length <= Texto.LIMITE_EXCECAO);
    }
}
