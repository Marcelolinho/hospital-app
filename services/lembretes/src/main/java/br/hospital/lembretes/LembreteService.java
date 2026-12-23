package br.hospital.lembretes;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Um ciclo: busca as consultas AGENDADA que começam na janela, sem lembrete enviado nem encerradas, e para cada uma grava a
 * tentativa, envia e grava o resultado. Envio com resultado incerto é repetido uma vez só: no máximo 2 SMS por consulta.
 *
 * shortcut: uma única réplica. Com mais de uma, o mesmo lembrete seria enviado por todas; antes da fatia 8 trocar por
 * trava no banco (select ... for update skip locked numa tabela de pendências) ou por uma única instância eleita.
 */
@Service
class LembreteService {

    private static final Logger log = LoggerFactory.getLogger(LembreteService.class);
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    record Pendente(UUID consultaId, Instant inicio, String telefone, String medico, String especialidade) {
    }

    private final JdbcClient jdbc;
    private final TwilioClient twilio;
    private final Clock clock;
    private final LembretesApplication.Lembrete config;

    LembreteService(JdbcClient jdbc, TwilioClient twilio, Clock clock, LembretesApplication.Lembrete config) {
        this.jdbc = jdbc;
        this.twilio = twilio;
        this.clock = clock;
        this.config = config;
    }

    /** fixedDelay: o ciclo seguinte só começa depois que o anterior termina. */
    @Scheduled(fixedDelayString = "${lembrete.intervalo}", initialDelayString = "${lembrete.intervalo}")
    void executarCiclo() {
        try {
            int enviados = 0;
            int falhas = 0;
            String primeiraFalha = null;
            for (UUID id : idsPendentes()) {
                try {
                    String falha = processar(id);
                    if (falha == null) {
                        enviados++;
                    } else if (!falha.isEmpty()) {
                        falhas++;
                        primeiraFalha = primeiraFalha == null ? falha : primeiraFalha;
                    }
                } catch (RuntimeException e) { // a falha de um envio (ou do banco) não impede os demais
                    falhas++;
                    primeiraFalha = primeiraFalha == null ? e.getClass().getSimpleName() : primeiraFalha;
                }
            }
            if (enviados + falhas > 0) { // uma linha por ciclo, sem dados pessoais
                log.info("Ciclo de lembretes: {} enviados, {} falhas{}", enviados, falhas,
                        primeiraFalha == null ? "" : " (primeira: " + primeiraFalha + ")");
            }
        } catch (RuntimeException e) { // banco fora do ar etc.: o agendador segue para o próximo ciclo
            log.warn("Ciclo de lembretes falhou: {}", e.getClass().getSimpleName());
        }
    }

    private List<UUID> idsPendentes() {
        Instant agora = clock.instant();
        return jdbc.sql(PENDENTES + " order by c.inicio, c.id")
                .param("agora", agora.atOffset(java.time.ZoneOffset.UTC))
                .param("ate", agora.plus(config.antecedencia()).atOffset(java.time.ZoneOffset.UTC))
                .param("id", null, java.sql.Types.OTHER)
                .query((rs, n) -> rs.getObject("id", UUID.class)).list();
    }

    /**
     * Confere o estado atual, grava a tentativa, envia e grava o resultado. Sem transação nem conexão aberta durante
     * a chamada HTTP: cada gravação é uma instrução em autocommit.
     *
     * @return null se enviou; "" se não havia o que enviar; o motivo, se falhou
     */
    private String processar(UUID id) {
        Instant agora = clock.instant();
        // o ADMIN pode ter cancelado a consulta, ou o paciente trocado o telefone, desde a busca do ciclo
        var atual = jdbc.sql(PENDENTES)
                .param("agora", agora.atOffset(java.time.ZoneOffset.UTC))
                .param("ate", agora.plus(config.antecedencia()).atOffset(java.time.ZoneOffset.UTC))
                .param("id", id).query(this::mapear).optional();
        if (atual.isEmpty()) {
            return "";
        }
        var p = atual.get();

        // A tentativa é gravada antes do envio; se não gravar, não envia (a exceção sobe e o item é pulado).
        // Uma tentativa em aberto achada aqui é queda no meio do envio e já conta como incerta.
        var incertas = registrarTentativa(id, agora);
        if (incertas.isEmpty()) {
            return "";
        }
        if (incertas.get() >= 2) {
            encerrar(id);
            return "";
        }

        return switch (twilio.enviar(p.telefone(), texto(p))) {
            case TwilioClient.Enviado e -> {
                gravarEnviado(id, e.sid());
                yield null;
            }
            case TwilioClient.FalhaCerta f -> {
                liberarTentativa(id); // o SMS não saiu: tenta no próximo ciclo, sem gastar o limite de incertas
                yield f.motivo();
            }
            case TwilioClient.Incerto i -> {
                registrarIncerta(id);
                yield i.motivo();
            }
        };
    }

    /** @return as incertas depois de registrar; vazio se a consulta não aceita mais tentativa (já enviada ou encerrada) */
    private java.util.Optional<Integer> registrarTentativa(UUID id, Instant agora) {
        return jdbc.sql("""
                insert into lembretes.lembrete as l (consulta_id, incertas, tentativa_em) values (:id, 0, :agora)
                on conflict (consulta_id) do update
                   set incertas = l.incertas + case when l.tentativa_em is not null then 1 else 0 end,
                       tentativa_em = :agora
                 where l.enviado_em is null and l.incertas < 2
                returning incertas""")
                .param("id", id).param("agora", agora.atOffset(java.time.ZoneOffset.UTC)).query(Integer.class).optional();
    }

    private void gravarEnviado(UUID id, String sid) {
        jdbc.sql("update lembretes.lembrete set enviado_em = :em, twilio_sid = :sid, tentativa_em = null where consulta_id = :id")
                .param("id", id).param("em", clock.instant().atOffset(java.time.ZoneOffset.UTC)).param("sid", sid).update();
    }

    private void liberarTentativa(UUID id) {
        jdbc.sql("update lembretes.lembrete set tentativa_em = null where consulta_id = :id").param("id", id).update();
    }

    private void registrarIncerta(UUID id) {
        int incertas = jdbc.sql("update lembretes.lembrete set incertas = incertas + 1, tentativa_em = null where consulta_id = :id returning incertas")
                .param("id", id).query(Integer.class).single();
        if (incertas >= 2) {
            log.warn("Consulta {} encerrada: dois resultados incertos no envio do lembrete", id);
        }
    }

    private void encerrar(UUID id) {
        log.warn("Consulta {} encerrada: dois resultados incertos no envio do lembrete", id);
        liberarTentativa(id);
    }

    private static String texto(Pendente p) {
        return "Lembrete: consulta com " + p.medico() + " (" + p.especialidade() + ") em "
                + DATA_HORA.format(p.inicio().atZone(SP)) + ".";
    }

    private Pendente mapear(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Pendente(rs.getObject("id", UUID.class), rs.getObject("inicio", java.time.OffsetDateTime.class).toInstant(),
                rs.getString("telefone"), rs.getString("medico"), rs.getString("especialidade"));
    }

    /** início estritamente depois de agora (consulta que já começou não recebe) e até agora + antecedência, inclusive. */
    private static final String PENDENTES = """
            select c.id, c.inicio, p.telefone, m.nome as medico, e.nome as especialidade
            from consultas.consulta c
            join consultas.paciente p on p.id = c.paciente_id
            join consultas.medico m on m.id = c.medico_id
            join consultas.especialidade e on e.id = m.especialidade_id
            where c.status = 'AGENDADA' and c.inicio > :agora and c.inicio <= :ate
              and (cast(:id as uuid) is null or c.id = :id)
              and not exists (select 1 from lembretes.lembrete l
                              where l.consulta_id = c.id and (l.enviado_em is not null or l.incertas >= 2))""";
}
