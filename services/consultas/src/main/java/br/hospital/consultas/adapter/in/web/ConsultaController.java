package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.application.ConsultaService;
import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.domain.Consulta;
import br.hospital.consultas.domain.Horario;
import br.hospital.consultas.domain.Motivo;
import br.hospital.consultas.domain.Papel;
import br.hospital.consultas.domain.StatusConsulta;
import br.hospital.consultas.domain.ValidacaoException;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** O POST /consultas é do gateway; aqui só leitura. */
@RestController
@RequestMapping("/consultas")
class ConsultaController {

    /** pacienteId e motivo null aparecem no JSON, apesar do non_null global. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Resposta(UUID id, UUID medicoId, UUID pacienteId, String inicio, StatusConsulta status, Motivo motivo) {
        static Resposta de(Consulta c) {
            return new Resposta(c.id(), c.medicoId(), c.pacienteId(),
                    DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(c.inicio().atZone(Horario.FUSO)), c.status(), c.motivo());
        }
    }

    private final ConsultaService service;

    ConsultaController(ConsultaService service) {
        this.service = service;
    }

    @GetMapping("/{id}")
    Resposta buscar(@PathVariable UUID id, Authentication auth) {
        return Resposta.de(service.buscar(id, ator(auth)));
    }

    @PostMapping("/{id}/cancelar")
    Resposta cancelar(@PathVariable UUID id, Authentication auth) {
        return Resposta.de(service.cancelar(id, ator(auth)));
    }

    @GetMapping
    Pagina<Resposta> listar(Authentication auth, @RequestParam(required = false) String de,
                            @RequestParam(required = false) String ate, @RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "20") int size) {
        var p = service.listar(ator(auth), instante(de), instante(ate), page, size);
        return new Pagina<>(p.content().stream().map(Resposta::de).toList(), p.page(), p.size(), p.totalElements(),
                p.totalPages());
    }

    private static Instant instante(String texto) {
        if (texto == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(texto).toInstant();
        } catch (DateTimeParseException e) {
            throw new ValidacaoException("data inválida: use ISO-8601 com offset");
        }
    }

    /** Papel de maior privilégio do token: ADMIN, depois MEDICO, depois PACIENTE. */
    private static Ator ator(Authentication auth) {
        Papel papel = Arrays.stream(Papel.values())
                .filter(p -> auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + p)))
                .findFirst().orElseThrow();
        return new Ator(((Jwt) auth.getPrincipal()).getSubject(), papel);
    }
}
