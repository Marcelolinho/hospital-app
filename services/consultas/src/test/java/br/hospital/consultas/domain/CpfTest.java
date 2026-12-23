package br.hospital.consultas.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CpfTest {

    @ParameterizedTest
    @ValueSource(strings = {"52998224725", "11144477735"})
    void aceitaCpfValido(String cpf) {
        assertTrue(Cpf.valido(cpf));
    }

    @ParameterizedTest
    @ValueSource(strings = {"52998224726", "52998224735", "5299822472", "529982247250", "529.982.247-25",
            "5299822472a", ""})
    void recusaDigitoErradoTamanhoEFormato(String cpf) {
        assertFalse(Cpf.valido(cpf));
    }

    /** Nestes a conta do dígito verificador fecha (ex.: 111.111.111-11), mas o CPF é inválido. */
    @ParameterizedTest
    @ValueSource(strings = {"00000000000", "11111111111", "22222222222", "33333333333", "44444444444", "55555555555",
            "66666666666", "77777777777", "88888888888", "99999999999"})
    void recusaTodosOsDigitosIguais(String cpf) {
        assertFalse(Cpf.valido(cpf));
    }

    @Test
    void recusaNulo() {
        assertFalse(Cpf.valido(null));
    }

    @Test
    void mensagemDeErroNaoTrazOCpf() {
        var e = org.junit.jupiter.api.Assertions.assertThrows(ValidacaoException.class,
                () -> new Paciente(java.util.UUID.randomUUID(), "sub", "Nome", "52998224726", "+5511999990000"));
        assertFalse(e.getMessage().contains("52998224726"));
        assertEquals("cpf inválido", e.getMessage());
    }
}
