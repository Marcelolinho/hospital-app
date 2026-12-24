package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.application.EspecialidadeService;
import br.hospital.consultas.domain.Especialidade;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/especialidades")
class EspecialidadeController {

    record Corpo(String nome) {
    }

    private final EspecialidadeService service;

    EspecialidadeController(EspecialidadeService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Especialidade criar(@RequestBody Corpo corpo, Authentication auth) {
        return service.criar(corpo.nome(), Atores.de(auth));
    }

    @GetMapping
    List<Especialidade> listar() {
        return service.listar();
    }

    @PutMapping("/{id}")
    Especialidade renomear(@PathVariable UUID id, @RequestBody Corpo corpo, Authentication auth) {
        return service.renomear(id, corpo.nome(), Atores.de(auth));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void excluir(@PathVariable UUID id, Authentication auth) {
        service.excluir(id, Atores.de(auth));
    }
}
