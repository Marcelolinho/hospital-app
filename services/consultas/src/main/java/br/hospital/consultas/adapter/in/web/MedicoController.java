package br.hospital.consultas.adapter.in.web;

import br.hospital.consultas.application.MedicoService;
import br.hospital.consultas.domain.Especialidade;
import br.hospital.consultas.domain.Medico;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/medicos")
class MedicoController {

    record Criacao(String nome, String crm, UUID especialidadeId, UUID keycloakUserId) {
    }

    record Edicao(String nome, UUID especialidadeId) {
    }

    /** keycloakUserId só vai preenchido nas respostas do ADMIN (POST e PUT); null some do JSON. */
    record Resposta(UUID id, String nome, String crm, Especialidade especialidade, UUID keycloakUserId) {
        static Resposta publica(Medico m) {
            return new Resposta(m.id(), m.nome(), m.crm(), m.especialidade(), null);
        }

        static Resposta completa(Medico m) {
            return new Resposta(m.id(), m.nome(), m.crm(), m.especialidade(), m.keycloakUserId());
        }
    }

    private final MedicoService service;

    MedicoController(MedicoService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Resposta criar(@RequestBody Criacao c, Authentication auth) {
        return Resposta.completa(service.criar(c.nome(), c.crm(), c.especialidadeId(), c.keycloakUserId(), Atores.de(auth)));
    }

    @GetMapping
    List<Resposta> listar(@RequestParam(required = false) UUID especialidadeId) {
        return service.listar(especialidadeId).stream().map(Resposta::publica).toList();
    }

    @GetMapping("/{id}")
    Resposta buscar(@PathVariable UUID id) {
        return Resposta.publica(service.buscar(id));
    }

    @PutMapping("/{id}")
    Resposta atualizar(@PathVariable UUID id, @RequestBody Edicao e, Authentication auth) {
        return Resposta.completa(service.atualizar(id, e.nome(), e.especialidadeId(), Atores.de(auth)));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void excluir(@PathVariable UUID id, Authentication auth) {
        service.excluir(id, Atores.de(auth));
    }
}
