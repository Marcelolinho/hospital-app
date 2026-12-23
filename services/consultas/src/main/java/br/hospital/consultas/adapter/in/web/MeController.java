package br.hospital.consultas.adapter.in.web;

import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

    record Me(String sub, List<String> papeis) {
    }

    @GetMapping("/me")
    Me me(Authentication auth) {
        var jwt = (Jwt) auth.getPrincipal();
        var papeis = auth.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(a -> a.startsWith("ROLE_")) // Spring Security 7 também põe FACTOR_* (ex.: FACTOR_BEARER)
                .map(a -> a.substring("ROLE_".length()))
                .sorted()
                .toList();
        return new Me(jwt.getSubject(), papeis);
    }
}
