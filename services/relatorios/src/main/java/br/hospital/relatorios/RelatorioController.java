package br.hospital.relatorios;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** O papel ADMIN é exigido na SecurityConfig, antes de qualquer validação de parâmetro e de ler o cache. */
@RestController
@RequestMapping("/relatorios")
class RelatorioController {

    private final RelatorioService service;

    RelatorioController(RelatorioService service) {
        this.service = service;
    }

    @GetMapping("/consultas-por-status")
    RelatorioService.PorStatus porStatus(@RequestParam(required = false) String de, @RequestParam(required = false) String ate) {
        return service.porStatus(Periodo.de(de, ate));
    }

    @GetMapping("/consultas-por-medico")
    RelatorioService.PorMedico porMedico(@RequestParam(required = false) String de, @RequestParam(required = false) String ate) {
        return service.porMedico(Periodo.de(de, ate));
    }
}
