package br.hospital.consultas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import br.hospital.consultas.application.Ator;
import br.hospital.consultas.application.ComandoAgendar;
import br.hospital.consultas.application.ConsultaService;
import br.hospital.consultas.application.EspecialidadeService;
import br.hospital.consultas.application.MedicoService;
import br.hospital.consultas.application.PacienteService;
import br.hospital.consultas.domain.ConflitoException;
import br.hospital.consultas.domain.Papel;
import br.hospital.log.RegistroAuditoria;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Auditoria por ação, só depois do commit: rollback, operação recusada e comando repetido não deixam registro. */
class AuditoriaIntegracaoTest extends IntegracaoBase {

    private static final Ator ADMIN = new Ator("sub-admin", Papel.ADMIN);
    private static final Instant FATO = Instant.parse("2031-05-06T07:08:09Z");

    @Autowired EspecialidadeService especialidades;
    @Autowired MedicoService medicos;
    @Autowired PacienteService pacientes;
    @Autowired ConsultaService consultas;
    @Autowired GravadorDeAuditoria auditoria;
    @Autowired RelogioDeTeste relogio;
    @Autowired TransactionTemplate transacao;

    private void confere(UUID recurso, int posicao, Ator ator, String acao, String tipo, String motivo) {
        // o AFTER_COMMIT roda na mesma thread, antes de o serviço devolver: o registro já está lá
        RegistroAuditoria r = auditoria.do_(recurso).get(posicao);
        assertEquals(ator.sub(), r.atorSub());
        assertEquals(ator.papel().name(), r.atorPapel());
        assertEquals(acao, r.acao());
        assertEquals(tipo, r.recursoTipo());
        assertEquals(motivo, r.motivo());
        assertEquals(FATO, r.instante(), "o instante é o do relógio do serviço ao processar, não o da gravação");
    }

    private static String crm() {
        return "%06d/SP".formatted(ThreadLocalRandom.current().nextInt(1_000_000));
    }

    private static String cpf(long base) {
        int[] d = new int[11];
        String b = "%09d".formatted(base);
        for (int i = 0; i < 9; i++) {
            d[i] = b.charAt(i) - '0';
        }
        for (int n = 9; n <= 10; n++) {
            int soma = 0;
            for (int i = 0; i < n; i++) {
                soma += d[i] * (n + 1 - i);
            }
            d[n] = soma % 11 < 2 ? 0 : 11 - soma % 11;
        }
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }

    private static Instant futuro() {
        return ZonedDateTime.of(2100 + ThreadLocalRandom.current().nextInt(900), 1 + ThreadLocalRandom.current().nextInt(12),
                1 + ThreadLocalRandom.current().nextInt(28), 10, 0, 0, 0, ZoneId.of("America/Sao_Paulo")).toInstant();
    }

    @Test
    void especialidadeCriadaEditadaEExcluida() {
        relogio.fixar(FATO);
        try {
            var e = especialidades.criar("Esp " + UUID.randomUUID(), ADMIN);
            especialidades.renomear(e.id(), e.nome(), ADMIN); // PUT com os mesmos dados também é edição
            especialidades.excluir(e.id(), ADMIN);

            assertEquals(3, auditoria.do_(e.id()).size());
            confere(e.id(), 0, ADMIN, "ESPECIALIDADE_CRIADA", "ESPECIALIDADE", null);
            confere(e.id(), 1, ADMIN, "ESPECIALIDADE_EDITADA", "ESPECIALIDADE", null);
            confere(e.id(), 2, ADMIN, "ESPECIALIDADE_EXCLUIDA", "ESPECIALIDADE", null);
        } finally {
            relogio.soltar();
        }
    }

    @Test
    void medicoCriadoEditadoEExcluido() {
        relogio.fixar(FATO);
        try {
            var e = especialidades.criar("Esp " + UUID.randomUUID(), ADMIN);
            var m = medicos.criar("Dr " + UUID.randomUUID(), crm(), e.id(), UUID.randomUUID(), ADMIN);
            medicos.atualizar(m.id(), "Novo nome", e.id(), ADMIN);
            medicos.excluir(m.id(), ADMIN);

            assertEquals(3, auditoria.do_(m.id()).size());
            confere(m.id(), 0, ADMIN, "MEDICO_CRIADO", "MEDICO", null);
            confere(m.id(), 1, ADMIN, "MEDICO_EDITADO", "MEDICO", null);
            confere(m.id(), 2, ADMIN, "MEDICO_EXCLUIDO", "MEDICO", null);
        } finally {
            relogio.soltar();
        }
    }

    @Test
    void pacienteCriadoEditadoEExcluidoPorQuemAgiu() {
        relogio.fixar(FATO);
        try {
            String sub = UUID.randomUUID().toString();
            var proprio = new Ator(sub, Papel.PACIENTE);
            var p = pacientes.criar(sub, "João", cpf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)), "+5511999990000");
            pacientes.atualizar(p.id(), "João 2", "+5511999990001", proprio);   // /pacientes/me
            pacientes.atualizar(p.id(), "João 3", "+5511999990002", ADMIN);    // /pacientes/{id}
            pacientes.excluir(p.id(), ADMIN);

            assertEquals(4, auditoria.do_(p.id()).size());
            confere(p.id(), 0, proprio, "PACIENTE_CRIADO", "PACIENTE", null);
            confere(p.id(), 1, proprio, "PACIENTE_EDITADO", "PACIENTE", null);
            confere(p.id(), 2, ADMIN, "PACIENTE_EDITADO", "PACIENTE", null);
            confere(p.id(), 3, ADMIN, "PACIENTE_EXCLUIDO", "PACIENTE", null);

            String sub2 = UUID.randomUUID().toString();
            var p2 = pacientes.criar(sub2, "Maria", cpf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)), "+5511999990000");
            pacientes.excluir(p2.id(), new Ator(sub2, Papel.PACIENTE));
            confere(p2.id(), 1, new Ator(sub2, Papel.PACIENTE), "PACIENTE_EXCLUIDO", "PACIENTE", null);
        } finally {
            relogio.soltar();
        }
    }

    @Test
    void consultaAgendadaRejeitadaECanceladaPorQuemAgiu() {
        var e = especialidades.criar("Esp " + UUID.randomUUID(), ADMIN);
        var m = medicos.criar("Dr " + UUID.randomUUID(), crm(), e.id(), UUID.randomUUID(), ADMIN);
        String sub = UUID.randomUUID().toString();
        var paciente = new Ator(sub, Papel.PACIENTE);
        pacientes.criar(sub, "Ana", cpf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)), "+5511999990000");
        var agendada = new ComandoAgendar(UUID.randomUUID(), m.id(), sub, futuro());
        var rejeitada = new ComandoAgendar(UUID.randomUUID(), UUID.randomUUID(), sub, futuro());
        var paraAdmin = new ComandoAgendar(UUID.randomUUID(), m.id(), sub, futuro());
        relogio.fixar(FATO);
        try {
            consultas.processar(agendada);
            consultas.processar(rejeitada);
            consultas.processar(paraAdmin);
            consultas.cancelar(agendada.id(), paciente);
            consultas.cancelar(paraAdmin.id(), ADMIN);

            assertEquals(2, auditoria.do_(agendada.id()).size());
            confere(agendada.id(), 0, paciente, "CONSULTA_AGENDADA", "CONSULTA", null);
            confere(agendada.id(), 1, paciente, "CONSULTA_CANCELADA", "CONSULTA", null);
            assertEquals(1, auditoria.do_(rejeitada.id()).size());
            confere(rejeitada.id(), 0, paciente, "CONSULTA_REJEITADA", "CONSULTA", "MEDICO_NAO_ENCONTRADO");
            confere(paraAdmin.id(), 1, ADMIN, "CONSULTA_CANCELADA", "CONSULTA", null);
        } finally {
            relogio.soltar();
        }
    }

    @Test
    void comandoRepetidoNaoGeraSegundoRegistro() {
        var e = especialidades.criar("Esp " + UUID.randomUUID(), ADMIN);
        var m = medicos.criar("Dr " + UUID.randomUUID(), crm(), e.id(), UUID.randomUUID(), ADMIN);
        String sub = UUID.randomUUID().toString();
        pacientes.criar(sub, "Ana", cpf(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L)), "+5511999990000");
        var c = new ComandoAgendar(UUID.randomUUID(), m.id(), sub, futuro());

        consultas.processar(c);
        consultas.processar(c);
        consultas.processar(c);

        assertEquals(1, auditoria.do_(c.id()).size());
    }

    @Test
    void rollbackEOperacaoRecusadaNaoDeixamRastro() {
        int antes = auditoria.total();

        // rollback: a operação roda dentro de uma transação que falha depois
        assertThrows(IllegalStateException.class, () -> transacao.executeWithoutResult(s -> {
            especialidades.criar("Esp " + UUID.randomUUID(), ADMIN);
            throw new IllegalStateException("falha depois");
        }));
        assertEquals(antes, auditoria.total(), "rollback não pode auditar");

        // operação recusada (409 por nome repetido, 404 por id inexistente)
        String nome = "Esp " + UUID.randomUUID();
        especialidades.criar(nome, ADMIN);
        assertEquals(antes + 1, auditoria.total());
        assertThrows(ConflitoException.class, () -> especialidades.criar(nome.toUpperCase(), ADMIN));
        assertThrows(RuntimeException.class, () -> especialidades.renomear(UUID.randomUUID(), "x", ADMIN));
        assertThrows(RuntimeException.class, () -> medicos.excluir(UUID.randomUUID(), ADMIN));
        assertEquals(antes + 1, auditoria.total());
    }

    @Test
    void registroDeAuditoriaNaoTemDadoPessoal() {
        // só identificadores: o tipo do registro não tem campo para nome, CPF, CRM nem telefone
        var campos = java.util.Arrays.stream(RegistroAuditoria.class.getRecordComponents()).map(c -> c.getName()).toList();
        assertEquals(List.of("id", "instante", "atorSub", "atorPapel", "acao", "recursoTipo", "recursoId", "motivo"), campos);
    }
}
