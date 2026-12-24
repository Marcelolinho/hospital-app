package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.domain.Papel;
import java.util.Arrays;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

final class Atores {

    private Atores() {
    }

    /** Papel de maior privilégio do token: ADMIN, depois MEDICO, depois PACIENTE. */
    static Ator de(Authentication auth) {
        Papel papel = Arrays.stream(Papel.values())
                .filter(p -> auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + p)))
                .findFirst().orElseThrow();
        return new Ator(((Jwt) auth.getPrincipal()).getSubject(), papel);
    }

    /** /pacientes/me só aceita PACIENTE (a SecurityConfig já barrou os outros). */
    static Ator paciente(Jwt jwt) {
        return new Ator(jwt.getSubject(), Papel.PACIENTE);
    }
}
