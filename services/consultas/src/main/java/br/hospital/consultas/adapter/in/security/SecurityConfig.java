package br.hospital.consultas.adapter.in.security;

import br.hospital.consultas.domain.Papel;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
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
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(conversor())))
                .build();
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
