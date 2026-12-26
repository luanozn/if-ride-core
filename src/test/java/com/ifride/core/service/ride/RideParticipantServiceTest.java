package com.ifride.core.service.ride;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.service.UserService;
import com.ifride.core.chat.model.entity.Conversation;
import com.ifride.core.chat.service.ConversationService;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.driver.model.enums.CnhCategory;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.RideMapper;
import com.ifride.core.ride.model.RideParticipant;
import com.ifride.core.ride.model.dto.RideParticipantRequestDTO;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideParticipantRepository;
import com.ifride.core.ride.service.RideParticipantService;
import com.ifride.core.ride.service.RideService;
import com.ifride.core.ride.service.validators.RideParticipantValidator;
import com.ifride.core.shared.exceptions.api.ConflictException;
import com.ifride.core.shared.exceptions.api.NotFoundException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RideParticipantServiceTest {

    @Mock
    private RideParticipantRepository repository;

    @Mock
    private RideService rideService;

    @Mock
    private RideParticipantValidator rideValidator;

    @Mock
    private RideMapper mapper;
    @Mock
    private UserService userService;
    @Mock
    private ConversationService conversationService;

    @InjectMocks
    private RideParticipantService service;

    private User passenger;
    private Ride ride;
    private RideParticipant participant;

    @BeforeEach
    void setUp() {
        passenger = new User();
        passenger.setId("passenger-1");
        passenger.setName("Passageiro Teste");
        passenger.setCpfEncrypted("36900423051");

        User driverUser = new User();
        driverUser.setId("driver-1");
        driverUser.setName("Motorista Teste");


        Driver driver = new Driver();
        driver.setId("driver-1");
        driver.setUser(driverUser);
        driver.setCnhCategory(CnhCategory.B);

        Vehicle vehicle = new Vehicle();
        vehicle.setCapacity(5);
        vehicle.setModel("Ford Fusion 2019");
        vehicle.setPlateEncrypted("AVP-3045");
        vehicle.setOwner(driver);

        ride = new Ride();
        ride.setId("ride-1");
        ride.setDriver(driver);
        ride.setRideStatus(RideStatus.SCHEDULED);
        ride.setVehicle(vehicle);
        ride.setDepartureTime(Instant.now().plus(2, ChronoUnit.HOURS));

        participant = new RideParticipant();
        participant.setId("part-1");
        participant.setPassenger(passenger);
        participant.setRide(ride);
        participant.setParticipantStatus(ParticipantStatus.PENDING);
    }

    @Nested
    @DisplayName("Solicitação de Vaga (requestSeat)")
    class RequestSeatTests {

        @Test
        @DisplayName("Deve solicitar vaga com sucesso e salvar")
        void shouldRequestSeatSuccessfully() {
            when(rideService.findById("ride-1")).thenReturn(ride);
            doNothing().when(rideValidator).validateRequest(any(), any(), any());

            service.requestSeat(passenger, "ride-1", new RideParticipantRequestDTO("Ponto A"));

            verify(repository).save(any(RideParticipant.class));
            verify(rideValidator).validateRequest(passenger, ride, "Ponto A");
        }

        @Test
        @DisplayName("Deve repassar exceção do validador")
        void shouldPropagateValidatorException() {
            when(rideService.findById("ride-1")).thenReturn(ride);
            doThrow(new ConflictException("Erro de validação"))
                    .when(rideValidator).validateRequest(any(), any(), any());

            assertThrows(ConflictException.class, () ->
                    service.requestSeat(passenger, "ride-1", new RideParticipantRequestDTO("Ponto A")));

            verify(repository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("Aceite de Participação (acceptParticipation)")
    class AcceptParticipationTests {

        @Test
        @DisplayName("Deve aceitar participação e manter status SCHEDULED se houver vagas")
        void shouldAcceptSuccessfullyWithSeatsRemaining() {
            when(repository.findById("part-1")).thenReturn(Optional.of(participant));
            when(repository.findPassengerIdById(any())).thenReturn(Optional.of("passenger-1"));
            when(rideService.getCurrentAvailableSeats("ride-1")).thenReturn(1);

            service.acceptParticipation("part-1", "driver-1");

            assertEquals(ParticipantStatus.ACCEPTED, participant.getParticipantStatus());
            verify(rideService).decrementAvailableSeats(ride);
            verify(rideService, never()).updateStatus(anyString(), any());
            verify(repository).rejectOverlappingRequests(
                    eq("passenger-1"),
                    eq("ride-1"),
                    eq(ride.getDepartureTime().minus(1, ChronoUnit.HOURS)),
                    eq(ride.getDepartureTime().plus(1, ChronoUnit.HOURS))
            );
            verify(conversationService).createIfAbsent(
                    "ride-1", "driver-1", "Motorista Teste", "passenger-1", "Passageiro Teste"
            );
        }

        @Test
        @DisplayName("Deve aceitar e atualizar para FULL quando as vagas acabarem")
        void shouldAcceptAndUpdateToFullWhenNoSeatsLeft() {
            when(repository.findById("part-1")).thenReturn(Optional.of(participant));
            when(repository.findPassengerIdById(any())).thenReturn(Optional.of("passenger-1"));
            when(rideService.getCurrentAvailableSeats("ride-1")).thenReturn(0);

            service.acceptParticipation("part-1", "driver-1");

            verify(rideService).updateStatus("ride-1", RideStatus.FULL);
            verify(repository).save(participant);
        }
    }

    @Nested
    @DisplayName("Rejeição de Participação (rejectParticipation)")
    class RejectParticipationTests {

        @Test
        @DisplayName("Deve rejeitar participação com sucesso")
        void shouldRejectSuccessfully() {
            when(repository.findById("part-1")).thenReturn(Optional.of(participant));

            service.rejectParticipation("part-1", "driver-1");

            assertEquals(ParticipantStatus.REJECTED, participant.getParticipantStatus());
            verify(rideValidator).validateRejection(participant, "driver-1");
        }
    }

    @Nested
    @DisplayName("Cancelamento (cancelParticipation)")
    class CancelParticipationTests {

        @Test
        @DisplayName("Deve cancelar e devolver vaga se estava aceito")
        void shouldCancelAndReturnSeatIfAccepted() {
            participant.setParticipantStatus(ParticipantStatus.ACCEPTED);
            when(repository.findById("part-1")).thenReturn(Optional.of(participant));
            var conversation = new Conversation();
            when(conversationService.getConversationByRideAndPassenger("ride-1", "passenger-1"))
                    .thenReturn(conversation);

            service.cancelParticipation("part-1", "passenger-1");

            assertEquals(ParticipantStatus.CANCELLED, participant.getParticipantStatus());
            assertTrue(conversation.isBlocked());
            verify(rideService).incrementAvailableSeats(ride);
            verify(conversationService).save(conversation);
        }

        @Test
        @DisplayName("Deve cancelar e voltar para SCHEDULED se carona estava FULL")
        void shouldRevertStatusToScheduledIfWasFull() {
            participant.setParticipantStatus(ParticipantStatus.ACCEPTED);
            ride.setRideStatus(RideStatus.FULL);
            when(repository.findById("part-1")).thenReturn(Optional.of(participant));
            when(conversationService.getConversationByRideAndPassenger("ride-1", "passenger-1"))
                    .thenReturn(new Conversation());

            service.cancelParticipation("part-1", "passenger-1");

            verify(rideService).updateStatus("ride-1", RideStatus.SCHEDULED);
        }

        @Test
        @DisplayName("Não deve alterar vagas se status era PENDING")
        void shouldNotChangeSeatsIfStatusWasPending() {
            participant.setParticipantStatus(ParticipantStatus.PENDING);
            when(repository.findById("part-1")).thenReturn(Optional.of(participant));

            service.cancelParticipation("part-1", "passenger-1");

            verify(rideService, never()).incrementAvailableSeats(any());
            verifyNoInteractions(conversationService);
        }
    }

    @Nested
    @DisplayName("Busca por ID (getById)")
    class GetByIdTests {
        @Test
        @DisplayName("Deve lançar NotFoundException quando ID não existir")
        void shouldThrowNotFound() {
            when(repository.findPassengerIdById("invalido")).thenReturn(Optional.empty());

            assertThrows(NotFoundException.class, () -> service.acceptParticipation("invalido", "driver-1"));
        }
    }
}