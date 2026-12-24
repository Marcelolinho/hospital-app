package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.application.Pagina;
import br.hospital.consultas.application.PacienteService;
import br.hospital.consultas.domain.Paciente;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** O acesso por papel (PACIENTE em /me, ADMIN no resto) é decidido na SecurityConfig, antes de qualquer método daqui. */
@RestController
@RequestMapping("/pacientes")
class PacienteController {

    record Criacao(String nome, String cpf, String telefone) {
    }

    record Edicao(String nome, String telefone) {
    }

    /** O sub não sai na API. */
    record Resposta(UUID id, String nome, String cpf, String telefone) {
        static Resposta de(Paciente p) {
            return new Resposta(p.id(), p.nome(), p.cpf(), p.telefone());
        }
    }

    private final PacienteService service;

    PacienteController(PacienteService service) {
        this.service = service;
    }

    @PostMapping("/me")
    @ResponseStatus(HttpStatus.CREATED)
    Resposta criar(@AuthenticationPrincipal Jwt jwt, @RequestBody Criacao c) {
        return Resposta.de(service.criar(jwt.getSubject(), c.nome(), c.cpf(), c.telefone()));
    }

    @GetMapping("/me")
    Resposta meu(@AuthenticationPrincipal Jwt jwt) {
        return Resposta.de(service.buscarPorSub(jwt.getSubject()));
    }

    @PutMapping("/me")
    Resposta editarMeu(@AuthenticationPrincipal Jwt jwt, @RequestBody Edicao e) {
        return Resposta.de(service.atualizar(service.buscarPorSub(jwt.getSubject()).id(), e.nome(), e.telefone(), Atores.paciente(jwt)));
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void excluirMeu(@AuthenticationPrincipal Jwt jwt) {
        service.excluir(service.buscarPorSub(jwt.getSubject()).id(), Atores.paciente(jwt));
    }

    @GetMapping
    Pagina<Resposta> listar(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        var p = service.listar(page, size);
        return new Pagina<>(p.content().stream().map(Resposta::de).toList(), p.page(), p.size(), p.totalElements(),
                p.totalPages());
    }

    @GetMapping("/{id}")
    Resposta buscar(@PathVariable UUID id) {
        return Resposta.de(service.buscar(id));
    }

    @PutMapping("/{id}")
    Resposta atualizar(@PathVariable UUID id, @RequestBody Edicao e, Authentication auth) {
        return Resposta.de(service.atualizar(id, e.nome(), e.telefone(), Atores.de(auth)));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void excluir(@PathVariable UUID id, Authentication auth) {
        service.excluir(id, Atores.de(auth));
    }
}
