package br.hospital.gateway;

import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import reactor.core.publisher.Mono;

@Configuration
@EnableWebFluxSecurity
class SecurityConfig {

    @Bean
    SecurityWebFilterChain chain(ServerHttpSecurity http) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable) // API stateless com Bearer
                .authorizeExchange(a -> a
                        .pathMatchers("/actuator/health").permitAll()
                        .pathMatchers(HttpMethod.POST, "/consultas").hasRole("PACIENTE")
                        .anyExchange().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(conversor()))
                        .authenticationEntryPoint((ex, e) -> Problemas.escrever(ex.getResponse(), HttpStatus.UNAUTHORIZED, null))
                        .accessDeniedHandler((ex, e) -> Problemas.escrever(ex.getResponse(), HttpStatus.FORBIDDEN, null)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((ex, ae) -> Problemas.escrever(ex.getResponse(), HttpStatus.UNAUTHORIZED, null))
                        .accessDeniedHandler((ex, ae) -> Problemas.escrever(ex.getResponse(), HttpStatus.FORBIDDEN, null)))
                .build();
    }

    /** Papéis de realm_access.roles viram ROLE_*. O gateway só olha o PACIENTE; o resto cada serviço decide. */
    private Converter<Jwt, Mono<AbstractAuthenticationToken>> conversor() {
        var conversor = new JwtAuthenticationConverter();
        conversor.setJwtGrantedAuthoritiesConverter(jwt -> {
            Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
            List<?> roles = realm == null ? List.of() : (List<?>) realm.getOrDefault("roles", List.of());
            return roles.stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                    .map(a -> (org.springframework.security.core.GrantedAuthority) a).toList();
        });
        return new ReactiveJwtAuthenticationConverterAdapter(conversor);
    }
}
