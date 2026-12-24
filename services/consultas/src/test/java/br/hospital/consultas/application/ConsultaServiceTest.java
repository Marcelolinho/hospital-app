package br.hospital.consultas.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.hospital.consultas.application.port.out.ConsultaRepositorio;
import br.hospital.consultas.application.port.out.MedicoRepositorio;
import br.hospital.consultas.application.port.out.PacienteRepositorio;
import br.hospital.consultas.domain.Consulta;
import br.hospital.consultas.domain.Motivo;
import br.hospital.consultas.domain.Paciente;
import br.hospital.consultas.domain.StatusConsulta;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

/** O desfecho do conflito de horário quando o dono do horário muda entre o insert e a checagem (sem banco). */
class ConsultaServiceTest {

    private static final Instant AGORA = Instant.parse("2030-01-01T12:00:00Z");
    private static final Instant INICIO = Instant.parse("2031-03-10T13:00:00Z"); // 10:00 em São Paulo

    ConsultaRepositorio consultas = mock(ConsultaRepositorio.class);
    MedicoRepositorio medicos = mock(MedicoRepositorio.class);
    PacienteRepositorio pacientes = mock(PacienteRepositorio.class);
    ApplicationEventPublisher eventos = mock(ApplicationEventPublisher.class);
    ConsultaService service;
    ComandoAgendar comando;

    @BeforeEach
    void preparar() {
        service = new ConsultaService(consultas, medicos, pacientes, Clock.fixed(AGORA, ZoneOffset.UTC), eventos, mock(Auditor.class));
        var paciente = new Paciente(UUID.randomUUID(), "sub", "Ana", "52998224725", "+5511999990000");
        comando = new ComandoAgendar(UUID.randomUUID(), UUID.randomUUID(), "sub", INICIO);
        when(pacientes.buscarParaAgendar("sub")).thenReturn(Optional.of(paciente));
        when(medicos.ativoParaAgendar(comando.medicoId())).thenReturn(Optional.of(true));
        when(consultas.existe(comando.id())).thenReturn(false);
    }

    private Consulta gravada(int vezes) {
        var captor = ArgumentCaptor.forClass(Consulta.class);
        verify(consultas, times(vezes)).inserir(captor.capture());
        return captor.getValue();
    }

    @Test
    void horarioLiberadoEntreOInsertEAChecagemTentaDeNovoEAgenda() {
        when(consultas.inserir(any())).thenReturn(false, true); // conflitou, e na segunda o dono já tinha cancelado
        when(consultas.medicoOcupado(any(), any())).thenReturn(false);
        when(consultas.pacienteOcupado(any(), any())).thenReturn(false);

        service.processar(comando);

        assertEquals(StatusConsulta.AGENDADA, gravada(2).status());
    }

    @Test
    void conflitoDoMedicoDaMedicoOcupadoENaoPacienteOcupado() {
        when(consultas.inserir(any())).thenReturn(false, true);
        when(consultas.medicoOcupado(any(), any())).thenReturn(true);

        service.processar(comando);

        var rejeitada = gravada(2);
        assertEquals(StatusConsulta.REJEITADA, rejeitada.status());
        assertEquals(Motivo.MEDICO_OCUPADO, rejeitada.motivo());
    }

    @Test
    void conflitoDoPacienteDaPacienteOcupado() {
        when(consultas.inserir(any())).thenReturn(false, true);
        when(consultas.medicoOcupado(any(), any())).thenReturn(false);
        when(consultas.pacienteOcupado(any(), any())).thenReturn(true);

        service.processar(comando);

        assertEquals(Motivo.PACIENTE_OCUPADO, gravada(2).motivo());
    }

    @Test
    void conflitoQueNuncaSeConfirmaNaoViraRejeicaoComMotivoFalso() {
        when(consultas.inserir(any())).thenReturn(false);
        when(consultas.medicoOcupado(any(), any())).thenReturn(false);
        when(consultas.pacienteOcupado(any(), any())).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> service.processar(comando));

        verify(consultas, times(3)).inserir(any());
        verify(eventos, never()).publishEvent(any(Object.class));
    }
}
