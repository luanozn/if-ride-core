package com.ifride.core.ride;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.chat.repository.ConversationRepository;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.driver.repository.VehicleRepository;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.dto.RideParticipantRequestDTO;
import com.ifride.core.ride.model.dto.RideParticipantResponseDTO;
import com.ifride.core.ride.model.dto.RideRequestDTO;
import com.ifride.core.ride.model.dto.RideResponseDTO;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideParticipantRepository;
import com.ifride.core.ride.repository.RideRepository;
import com.ifride.core.shared.config.LocalEmailService;
import com.ifride.core.shared.test.BaseIT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.BDDAssertions.then;
import static org.awaitility.Awaitility.await;

class RideLifecycleIT extends BaseIT {

    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private RideRepository rideRepository;
    @Autowired private RideParticipantRepository participantRepository;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private LocalEmailService localEmailService;

    private Vehicle vehicle;
    private String driverToken;
    private String passengerToken;
    private String passenger2Token;
    private String passengerEmail;

    @BeforeEach
    void setUp() {
        localEmailService.clear();

        User driverUser = createUser("driver-" + UUID.randomUUID() + "@ifride.com", Role.DRIVER);
        Driver driver = createDriverTo(driverUser);

        vehicle = new Vehicle();
        vehicle.setOwner(driver);
        vehicle.setModel("Fiat Argo");
        vehicle.setPlateEncrypted(crypto.encrypt("ABC1D23"));
        vehicle.setCapacity(4);
        vehicleRepository.save(vehicle);

        passengerEmail = "passenger1-" + UUID.randomUUID() + "@ifride.com";
        User passengerUser = createUser(passengerEmail, Role.PASSENGER);
        User passengerUser2 = createUser("passenger2-" + UUID.randomUUID() + "@ifride.com", Role.PASSENGER);

        driverToken = getToken(driverUser.getEmail());
        passengerToken = getToken(passengerUser.getEmail());
        passenger2Token = getToken(passengerUser2.getEmail());
    }

    @AfterEach
    void tearDown() {
        localEmailService.clear();
    }

    @Nested
    @DisplayName("Ciclo de Vida da Carona e Concorrência de Vagas")
    class RideLifecycleAndConcurrency {

        @Test
        @DisplayName("Deve criar carona, aceitar passageiro, lotar e impedir overbooking")
        void shouldCreateRideAcceptPassengerAndPreventOverbooking() {
            var rideRequest = new RideRequestDTO(
                    vehicle.getId(), "Campus Central", "Terminal Rodoviário",
                    List.of("Ponto A"), Instant.now().plus(2, ChronoUnit.HOURS),
                    1, BigDecimal.TEN, false, null, null
            );

            var createRideResponse = rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class);

            then(createRideResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            then(Objects.requireNonNull(createRideResponse.getBody()).availableSeats()).isEqualTo(1);
            String rideId = createRideResponse.getBody().id();

            var seatRequest = new RideParticipantRequestDTO("Ponto A");
            var requestSeatResponse = rest.exchange("/v1/rides/" + rideId + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(seatRequest, createHeaders(passengerToken)), RideParticipantResponseDTO.class);

            then(requestSeatResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            String participantId = Objects.requireNonNull(requestSeatResponse.getBody()).id();

            var acceptResponse = rest.exchange("/v1/ride-participant/" + participantId + "/accept",
                    HttpMethod.PATCH, new HttpEntity<>(createHeaders(driverToken)), Void.class);
            then(acceptResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

            Ride updatedRide = rideRepository.findById(rideId).orElseThrow();
            then(updatedRide.getAvailableSeats()).isZero();
            then(updatedRide.getRideStatus()).isEqualTo(RideStatus.FULL);

            var overbookingResponse = rest.exchange("/v1/rides/" + rideId + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(seatRequest, createHeaders(passenger2Token)), Void.class);
            then(overbookingResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        @DisplayName("Deve iniciar e finalizar a carona alterando os estados corretamente")
        void shouldStartAndFinishRide() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(20, ChronoUnit.MINUTES), 3, BigDecimal.ZERO, false, null, null);

            var createResponse = rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class);
            String rideId = Objects.requireNonNull(createResponse.getBody()).id();

            var startResponse = rest.exchange("/v1/rides/" + rideId + "/start", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);
            then(startResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

            then(rideRepository.findById(rideId).orElseThrow().getRideStatus()).isEqualTo(RideStatus.IN_PROGRESS);

            var finishResponse = rest.exchange("/v1/rides/" + rideId + "/finish", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);
            then(finishResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

            then(rideRepository.findById(rideId).orElseThrow().getRideStatus()).isEqualTo(RideStatus.FINISHED);
        }

        @Test
        @DisplayName("Deve cancelar participação devolvendo vaga e voltando status para SCHEDULED")
        void shouldCancelParticipationAndReturnSeat() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(2, ChronoUnit.HOURS), 1, BigDecimal.TEN, false, null, null);
            var rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class).getBody()).id();

            var seatId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            rest.exchange("/v1/ride-participant/" + seatId + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            then(rideRepository.findById(rideId).orElseThrow().getRideStatus()).isEqualTo(RideStatus.FULL);

            var cancelResponse = rest.exchange("/v1/ride-participant/" + seatId + "/cancel",
                    HttpMethod.PATCH, new HttpEntity<>(createHeaders(passengerToken)), Void.class);
            then(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

            var updatedRide = rideRepository.findById(rideId).orElseThrow();
            then(updatedRide.getAvailableSeats()).isEqualTo(1);
            then(updatedRide.getRideStatus()).isEqualTo(RideStatus.SCHEDULED);
        }

        @Test
        @DisplayName("Deve cancelar a carona inteira, cancelar passageiros, notificar por e-mail e bloquear chat")
        void shouldCancelRideAndNotifyPassengers() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "Pires do Rio", "IF Goiano", List.of(),
                    Instant.now().plus(2, ChronoUnit.HOURS), 2, BigDecimal.TEN, false, null, null);
            var rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class).getBody()).id();

            var seatId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("Pires do Rio"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            rest.exchange("/v1/ride-participant/" + seatId + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            var cancelResponse = rest.exchange("/v1/rides/" + rideId + "/cancel", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);
            then(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

            then(rideRepository.findById(rideId).orElseThrow().getRideStatus()).isEqualTo(RideStatus.CANCELLED);
            then(participantRepository.findById(seatId).orElseThrow().getParticipantStatus()).isEqualTo(ParticipantStatus.CANCELLED);

            await().atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(100))
                    .untilAsserted(() -> {
                        var emailCall = localEmailService.lastCallTo(passengerEmail);
                        then(emailCall).isPresent();
                        then(emailCall.get().subject()).contains("Carona Cancelada");

                        var conversations = conversationRepository.findByRideId(rideId);
                        then(conversations).isNotEmpty();
                        then(conversations.get(0).isBlocked()).isTrue();
                    });
        }
    }

    @Nested
    @DisplayName("Buscas com parâmetros")
    class SearchWithParams {
        @Test
        @DisplayName("Deve buscar caronas por origem e destino usando Specifications")
        void shouldSearchRidesByOriginAndDestination() {
            rest.exchange("/v1/rides", HttpMethod.POST, new HttpEntity<>(new RideRequestDTO(
                    vehicle.getId(), "Campus Central", "Terminal", List.of(),
                    Instant.now().plus(2, ChronoUnit.HOURS), 3, BigDecimal.TEN, false, null, null),
                    createHeaders(driverToken)), RideResponseDTO.class);

            rest.exchange("/v1/rides", HttpMethod.POST, new HttpEntity<>(new RideRequestDTO(
                    vehicle.getId(), "Shopping", "Centro", List.of(),
                    Instant.now().plus(3, ChronoUnit.HOURS), 3, BigDecimal.TEN, false, null, null),
                    createHeaders(driverToken)), RideResponseDTO.class);

            var response = rest.exchange("/v1/rides?origin=Campus", HttpMethod.GET,
                    new HttpEntity<>(createHeaders(passengerToken)), String.class);

            then(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            then(response.getBody()).contains("Campus Central");
            then(response.getBody()).doesNotContain("Shopping");
        }
    }
}