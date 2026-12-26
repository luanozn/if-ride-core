package com.ifride.core.service.ride.service;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.chat.service.ConversationService;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.driver.model.enums.CnhCategory;
import com.ifride.core.driver.service.DriverService;
import com.ifride.core.driver.service.VehicleService;
import com.ifride.core.events.ride.models.RideCancelledEvent;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.RideMapper;
import com.ifride.core.ride.model.dto.RideRequestDTO;
import com.ifride.core.ride.model.dto.RideResponseDTO;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideParticipantRepository;
import com.ifride.core.ride.repository.RideRepository;
import com.ifride.core.ride.service.RideService;
import com.ifride.core.ride.service.validators.RideValidator;
import com.ifride.core.shared.exceptions.api.ConflictException;
import com.ifride.core.shared.utils.DateTimeUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.inOrder;

@ExtendWith(MockitoExtension.class)
class RideServiceTest {

    @Mock private RideRepository repository;
    @Mock private RideParticipantRepository participantRepository;
    @Mock private ConversationService conversationService;
    @Mock private DriverService driverService;
    @Mock private VehicleService vehicleService;
    @Mock private RideValidator validator;
    @Mock private RideMapper mapper;
    @Mock private Clock clock;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private DateTimeUtils dateTimeUtils;

    @InjectMocks
    private RideService service;

    private Ride ride;
    private User driverUser;
    private Driver driver;
    private Vehicle vehicle;

    @BeforeEach
    void setUp() {
        driverUser = new User();
        driverUser.setId("d1");
        driverUser.setName("Motorista Teste");
        driverUser.setEmail("driver@ifride.com");

        driver = new Driver();
        driver.setId("d1");
        driver.setUser(driverUser);
        driver.setCnhCategory(CnhCategory.AB);

        vehicle = new Vehicle();
        vehicle.setId("v1");
        vehicle.setOwner(driver);
        vehicle.setModel("Fiat Argo");
        vehicle.setColor("Prata");
        vehicle.setCapacity(4);

        ride = new Ride();
        ride.setId("r1");
        ride.setDriver(driver);
        ride.setVehicle(vehicle);
        ride.setRideStatus(RideStatus.SCHEDULED);
        ride.setOrigin("A");
        ride.setDestination("B");
    }

    /**
     * Stub do mapper: espelha os campos essenciais da Ride no DTO devolvido.
     * `vehicle` e `driver` ficam nulos — o teste de unidade do service não
     * exercita a conversão de VehicleMapper/DriverSummaryDTO.
     */
    private void stubMapperToEchoRide() {
        given(mapper.toDto(any(Ride.class))).willAnswer(inv -> {
            Ride r = inv.getArgument(0);
            return new RideResponseDTO(
                    r.getId(), null, null,
                    r.getOrigin(), r.getDestination(),
                    r.getPickupPoints(), r.getAvailableSeats(), r.getPrice(),
                    r.getDepartureTime(), r.getRideStatus(), r.isRecurrent()
            );
        });
    }

    @Nested
    @DisplayName("Criação de Carona")
    class RideCreation {

        @Test
        @DisplayName("Deve criar a carona com sucesso quando os dados forem válidos")
        void shouldCreateRideSuccessfully() {
            var dto = new RideRequestDTO(
                    "v1", "A", "B", List.of("Ponto X"), Instant.now().plus(2, ChronoUnit.HOURS),
                    3, BigDecimal.TEN, false, null, null
            );

            given(mapper.toEntity(eq(dto), eq(driver), eq(vehicle)))
                    .willAnswer(inv -> {
                        Ride r = new Ride();
                        r.setDriver(inv.getArgument(1));
                        r.setVehicle(inv.getArgument(2));
                        r.setOrigin(dto.origin());
                        r.setDestination(dto.destination());
                        r.setPickupPoints(dto.pickupPoints());
                        r.setAvailableSeats(dto.availableSeats());
                        r.setTotalSeats(dto.availableSeats());
                        r.setPrice(dto.price() != null ? dto.price() : BigDecimal.ZERO);
                        r.setDepartureTime(dateTimeUtils.getDepartureTime(dto));
                        return r;
                    });
            given(driverService.findById("d1")).willReturn(driver);
            given(vehicleService.findById("v1")).willReturn(vehicle);
            given(repository.save(any(Ride.class))).willAnswer(inv -> inv.getArgument(0));
            given(dateTimeUtils.getDepartureTime(eq(dto))).willReturn(Instant.now().plus(2, ChronoUnit.HOURS));
            stubMapperToEchoRide();

            var response = service.createRide("d1", dto);

            assertThat(response.origin()).isEqualTo("A");
            assertThat(response.destination()).isEqualTo("B");
            assertThat(response.pickupPoints()).containsExactly("Ponto X");

            verify(validator).validateRideCreation(driver, vehicle, dto);

            ArgumentCaptor<Ride> captor = ArgumentCaptor.forClass(Ride.class);
            verify(mapper).toDto(captor.capture());
            Ride mapped = captor.getValue();
            assertThat(mapped.getDriver()).isSameAs(driver);
            assertThat(mapped.getVehicle()).isSameAs(vehicle);
            assertThat(mapped.getOrigin()).isEqualTo("A");
            assertThat(mapped.getDestination()).isEqualTo("B");
            assertThat(mapped.getAvailableSeats()).isEqualTo(3);
            assertThat(mapped.getTotalSeats()).isEqualTo(3);
        }

        @Test
        @DisplayName("Deve definir preço zero quando o DTO não informa preço")
        void shouldDefaultPriceToZeroWhenNull() {
            var dto = new RideRequestDTO(
                    "v1", "A", "B", null, Instant.now().plus(2, ChronoUnit.HOURS),
                    2, null, false, null, null
            );

            given(mapper.toEntity(eq(dto), eq(driver), eq(vehicle)))
                    .willAnswer(inv -> {
                        Ride r = new Ride();
                        r.setDriver(inv.getArgument(1));
                        r.setVehicle(inv.getArgument(2));
                        r.setOrigin(dto.origin());
                        r.setDestination(dto.destination());
                        r.setPickupPoints(dto.pickupPoints());
                        r.setAvailableSeats(dto.availableSeats());
                        r.setTotalSeats(dto.availableSeats());
                        r.setPrice(dto.price() != null ? dto.price() : BigDecimal.ZERO);
                        r.setDepartureTime(dateTimeUtils.getDepartureTime(dto));
                        return r;
                    });
            given(driverService.findById("d1")).willReturn(driver);
            given(vehicleService.findById("v1")).willReturn(vehicle);
            given(repository.save(any(Ride.class))).willAnswer(inv -> inv.getArgument(0));
            given(dateTimeUtils.getDepartureTime(eq(dto))).willReturn(Instant.now().plus(2, ChronoUnit.HOURS));
            stubMapperToEchoRide();

            service.createRide("d1", dto);

            ArgumentCaptor<Ride> captor = ArgumentCaptor.forClass(Ride.class);
            verify(repository).save(captor.capture());
            assertThat(captor.getValue().getPrice()).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    @Nested
    @DisplayName("Gerenciamento e Concorrência de Vagas")
    class SeatControl {

        @Test
        @DisplayName("Deve lançar exceção se a carona lotar durante a reserva (Condição de Corrida)")
        void shouldBlockSeatRaceCondition() {
            given(repository.decrementAvailableSeats("r1")).willReturn(0);

            assertThatThrownBy(() -> service.decrementAvailableSeats(ride))
                    .isInstanceOf(ConflictException.class)
                    .hasMessageContaining("Carona já está lotada");
        }

        @Test
        @DisplayName("Deve lançar exceção ao devolver vaga se o limite do veículo já foi atingido")
        void shouldBlockReturningSeatExceedingCapacity() {
            given(repository.incrementAvailableSeats("r1")).willReturn(0);

            assertThatThrownBy(() -> service.incrementAvailableSeats(ride))
                    .isInstanceOf(ConflictException.class)
                    .hasMessageContaining("Limite do veículo atingido");
        }
    }

    @Nested
    @DisplayName("Transições de Estado da Carona")
    class StateTransitions {

        @Test
        @DisplayName("Deve mudar o status para IN_PROGRESS ao iniciar a carona")
        void shouldStartRide() {
            given(repository.findById("r1")).willReturn(Optional.of(ride));

            service.startRide("r1", driverUser);

            verify(validator).validateRideUpdate(ride, driverUser, RideStatus.IN_PROGRESS);
            verify(repository).updateStatus("r1", RideStatus.IN_PROGRESS);
            verifyNoInteractions(eventPublisher);
        }

        @Test
        @DisplayName("Deve finalizar a carona e bloquear as conversas na mesma operação")
        void shouldFinishRideAndBlockChats() {
            ride.setRideStatus(RideStatus.IN_PROGRESS);
            given(repository.findById("r1")).willReturn(Optional.of(ride));

            service.finishRide("r1", driverUser);

            verify(validator).validateRideUpdate(ride, driverUser, RideStatus.FINISHED);
            verify(repository).updateStatus("r1", RideStatus.FINISHED);
            verify(conversationService).blockConversationsForRide("r1");
            verifyNoInteractions(eventPublisher);
        }

        @Test
        @DisplayName("Deve cancelar a carona e bloquear conversas antes de publicar e-mails")
        void shouldCancelRideAndBlockChats() {
            given(repository.findByIdForUpdate("r1")).willReturn(Optional.of(ride));
            given(participantRepository.findByRideIdAndParticipantStatusIn(
                    eq("r1"), any(), any(Pageable.class)
            )).willReturn(new PageImpl<>(List.of()));

            service.cancelRide("r1", driverUser);

            verify(validator).validateRideCancellation(ride, driverUser);
            verify(repository).updateStatus("r1", RideStatus.CANCELLED);
            verify(participantRepository).cancelAllActiveParticipantsByRideId("r1");
            var inOrder = inOrder(conversationService, eventPublisher);
            inOrder.verify(conversationService).blockConversationsForRide("r1");
            inOrder.verify(eventPublisher).publishEvent(new RideCancelledEvent("r1", List.of(), "A", "B"));
        }
    }

    @Nested
    @DisplayName("Desativação de Recorrência")
    class RecurrenceManagement {

        @Test
        @DisplayName("Deve desativar a recorrência e salvar a carona")
        void shouldDisableRecurrence() {
            ride.setRecurrent(true);
            given(repository.findById("r1")).willReturn(Optional.of(ride));

            service.disableRecurrence("r1", driverUser);

            verify(validator).validateDisableRecurrence(ride, driverUser);
            assertThat(ride.isRecurrent()).isFalse();
            verify(repository).save(ride);
        }
    }

    @Nested
    @DisplayName("Buscas paginadas")
    class PagedQueries {

        @Test
        @DisplayName("Deve mapear cada carona da página usando o RideMapper")
        void shouldMapEachRideInAvailablePage() {
            given(clock.instant()).willReturn(Instant.now());
            Pageable pageable = PageRequest.of(0, 10);
            Page<Ride> page = new PageImpl<>(List.of(ride), pageable, 1);

            given(repository.findAll(any(Specification.class), eq(pageable))).willReturn(page);
            stubMapperToEchoRide();

            var result = service.findAvailableRides(null, null, false, null, pageable);

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().get(0).origin()).isEqualTo("A");
            verify(mapper).toDto(ride);
        }

        @Test
        @DisplayName("Deve mapear cada carona da página do motorista usando o RideMapper")
        void shouldMapEachRideInDriverPage() {
            Pageable pageable = PageRequest.of(0, 10);
            Page<Ride> page = new PageImpl<>(List.of(ride), pageable, 1);
            given(repository.findByDriverIdOrderByDepartureTimeDesc("d1", pageable)).willReturn(page);
            stubMapperToEchoRide();

            var result = service.findMyRidesAsDriver("d1", pageable);

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().get(0).destination()).isEqualTo("B");
            verify(mapper).toDto(ride);
        }
    }
}