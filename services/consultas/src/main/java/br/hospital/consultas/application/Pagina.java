package br.hospital.consultas.application;

import java.util.List;

public record Pagina<T>(List<T> content, int page, int size, long totalElements, long totalPages) {

    public static void validar(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new br.hospital.consultas.domain.ValidacaoException("page deve ser >= 0 e size de 1 a 100");
        }
    }
}
