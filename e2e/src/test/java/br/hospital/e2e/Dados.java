package br.hospital.e2e;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Valores inéditos por chamada, porque o ambiente nunca é resetado. */
final class Dados {

    static final List<String> UFS = List.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT", "MS",
            "MG", "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO");

    private Dados() {
    }

    /** Oito letras minúsculas; só letras, para a variação de maiúsculas fazer sentido. */
    static String token() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            sb.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
        }
        return sb.toString();
    }

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    static String crm() {
        int numero = ThreadLocalRandom.current().nextInt(1_000_000);
        return String.format("%06d/%s", numero, UFS.get(ThreadLocalRandom.current().nextInt(UFS.size())));
    }

    /** CPF de 11 dígitos com dígitos verificadores corretos. */
    static String cpf() {
        int[] d = new int[11];
        do {
            for (int i = 0; i < 9; i++) {
                d[i] = ThreadLocalRandom.current().nextInt(10);
            }
        } while (java.util.Arrays.stream(d, 0, 9).distinct().count() == 1);
        d[9] = digito(d, 9);
        d[10] = digito(d, 10);
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }

    private static int digito(int[] d, int n) {
        int soma = 0;
        for (int i = 0; i < n; i++) {
            soma += d[i] * (n + 1 - i);
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }

    /** Celular E.164 do Brasil: +55, DDD, 9 e oito dígitos. */
    static String telefone() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return String.format("+55%d9%08d", 11 + r.nextInt(89), r.nextInt(100_000_000));
    }
}
