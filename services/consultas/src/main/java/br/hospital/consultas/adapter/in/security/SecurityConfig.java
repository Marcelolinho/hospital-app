package br.hospital.consultas.adapter.in.security;

import br.hospital.consultas.domain.Papel;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {

    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable) // API stateless com Bearer
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers("/me").authenticated()
                        .requestMatchers(HttpMethod.GET, "/especialidades/**", "/medicos/**", "/consultas/**")
                                .hasAnyRole("ADMIN", "MEDICO", "PACIENTE")
                        .requestMatchers(HttpMethod.POST, "/consultas/*/cancelar").hasAnyRole("ADMIN", "PACIENTE")
                        .requestMatchers("/especialidades/**", "/medicos/**").hasRole("ADMIN")
                        .requestMatchers("/pacientes/me/**").hasRole("PACIENTE")
                        .requestMatchers("/pacientes/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(conversor()))
                        .authenticationEntryPoint((req, res, e) -> problema(res, HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((req, res, e) -> problema(res, HttpStatus.FORBIDDEN)))
                .build();
    }

    /** O papel é decidido aqui, antes do corpo ser lido e do recurso ser buscado. */
    private static void problema(HttpServletResponse res, HttpStatus status) throws IOException {
        res.setStatus(status.value());
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value() + "}");
    }

    /** Só ADMIN, MEDICO e PACIENTE de realm_access.roles viram authorities; o resto (offline_access etc.) é ignorado. */
    private JwtAuthenticationConverter conversor() {
        var conversor = new JwtAuthenticationConverter();
        conversor.setJwtGrantedAuthoritiesConverter(jwt -> {
            Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
            List<?> roles = realm == null ? List.of() : (List<?>) realm.getOrDefault("roles", List.of());
            return Arrays.stream(Papel.values())
                    .filter(p -> roles.contains(p.name()))
                    .<GrantedAuthority>map(p -> new SimpleGrantedAuthority("ROLE_" + p.name()))
                    .toList();
        });
        return conversor;
    }
}
