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
import com.ifride.core.shared.services.RandomizedEncryptorService;
import com.ifride.core.shared.test.BaseIT;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.BDDAssertions.then;
import static org.awaitility.Awaitility.await;

class RideLifecycleIT extends BaseIT {

    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private RideRepository rideRepository;
    @Autowired private RideParticipantRepository participantRepository;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private LocalEmailService localEmailService;
    @Autowired private RandomizedEncryptorService randomizedCrypto;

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

        @Test
        @DisplayName("Deve detectar conflito entre carona manual e padrão de recorrência ativa")
        void shouldDetectConflictWithRecurrentPattern() {
            var recurrentRequest = new RideRequestDTO(
                    vehicle.getId(), "A", "B", List.of(),
                    null, 3, BigDecimal.TEN, true,
                    DayOfWeek.MONDAY, LocalTime.of(8, 0)
            );
            var recurrentResponse = rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(recurrentRequest, createHeaders(driverToken)), RideResponseDTO.class);
            then(recurrentResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

            LocalDate nextMonday = LocalDate.now(ZoneId.of("America/Sao_Paulo"))
                    .with(TemporalAdjusters.next(DayOfWeek.MONDAY));
            Instant candidate = nextMonday.atTime(8, 30)
                    .atZone(ZoneId.of("America/Sao_Paulo")).toInstant();

            var manualRequest = new RideRequestDTO(
                    vehicle.getId(), "C", "D", List.of(),
                    candidate, 3, BigDecimal.TEN, false, null, null
            );
            var manualResponse = rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(manualRequest, createHeaders(driverToken)), Void.class);

            then(manualResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
    }

    @Nested
    @DisplayName("Concorrência em Aceitação de Caronas Conflitantes")
    class OverlappingRideAcceptanceConcurrency {

        @Test
        @DisplayName("Deve permitir apenas um aceite quando dois motoristas aceitam o mesmo passageiro simultaneamente em caronas conflitantes")
        void shouldPreventConcurrentAcceptanceInOverlappingRides() throws Exception {
            User driver2User = createUser("driver2-" + UUID.randomUUID() + "@ifride.com", Role.DRIVER);
            Driver driver2 = createDriverTo(driver2User);

            Vehicle vehicle2 = new Vehicle();
            vehicle2.setOwner(driver2);
            vehicle2.setModel("Hyundai HB20");
            vehicle2.setPlateEncrypted(crypto.encrypt("XYZ9K88"));
            vehicle2.setCapacity(4);
            vehicleRepository.save(vehicle2);

            String driver2Token = getToken(driver2User.getEmail());

            Instant baseDeparture = Instant.now().plus(2, ChronoUnit.HOURS);

            var ride1Request = new RideRequestDTO(
                    vehicle.getId(), "Campus Central", "Terminal Rodoviário",
                    List.of("Ponto A"), baseDeparture,
                    3, BigDecimal.TEN, false, null, null
            );
            var ride2Request = new RideRequestDTO(
                    vehicle2.getId(), "Campus Central", "Terminal Rodoviário",
                    List.of("Ponto B"), baseDeparture.plus(30, ChronoUnit.MINUTES),
                    3, BigDecimal.TEN, false, null, null
            );

            String ride1Id = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(ride1Request, createHeaders(driverToken)), RideResponseDTO.class).getBody()).id();
            String ride2Id = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(ride2Request, createHeaders(driver2Token)), RideResponseDTO.class).getBody()).id();

            var seat1Response = rest.exchange("/v1/rides/" + ride1Id + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("Ponto A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class);
            var seat2Response = rest.exchange("/v1/rides/" + ride2Id + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("Ponto B"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class);

            then(seat1Response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            then(seat2Response.getStatusCode()).isEqualTo(HttpStatus.CREATED);

            String participant1Id = Objects.requireNonNull(seat1Response.getBody()).id();
            String participant2Id = Objects.requireNonNull(seat2Response.getBody()).id();

            CountDownLatch readyLatch = new CountDownLatch(2);
            CountDownLatch startLatch = new CountDownLatch(1);

            Callable<HttpStatusCode> acceptFirstRide = () -> {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                return rest.exchange(
                        "/v1/ride-participant/" + participant1Id + "/accept",
                        HttpMethod.PATCH,
                        new HttpEntity<>(createHeaders(driverToken)),
                        Void.class
                ).getStatusCode();
            };

            Callable<HttpStatusCode> acceptSecondRide = () -> {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                return rest.exchange(
                        "/v1/ride-participant/" + participant2Id + "/accept",
                        HttpMethod.PATCH,
                        new HttpEntity<>(createHeaders(driver2Token)),
                        Void.class
                ).getStatusCode();
            };

            List<HttpStatusCode> statuses;
            try (var executor = Executors.newFixedThreadPool(2)) {
                var futureOne = executor.submit(acceptFirstRide);
                var futureTwo = executor.submit(acceptSecondRide);

                then(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
                startLatch.countDown();

                statuses = List.of(
                        futureOne.get(10, TimeUnit.SECONDS),
                        futureTwo.get(10, TimeUnit.SECONDS)
                );
            }

            then(statuses).containsExactlyInAnyOrder(HttpStatus.NO_CONTENT, HttpStatus.CONFLICT);

            await().atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(100))
                    .untilAsserted(() -> {
                        var updatedParticipant1 = participantRepository.findById(participant1Id).orElseThrow();
                        var updatedParticipant2 = participantRepository.findById(participant2Id).orElseThrow();

                        then(List.of(updatedParticipant1.getParticipantStatus(), updatedParticipant2.getParticipantStatus()))
                                .containsExactlyInAnyOrder(ParticipantStatus.ACCEPTED, ParticipantStatus.REJECTED);

                        var updatedRide1 = rideRepository.findById(ride1Id).orElseThrow();
                        var updatedRide2 = rideRepository.findById(ride2Id).orElseThrow();

                        then(List.of(updatedRide1.getAvailableSeats(), updatedRide2.getAvailableSeats()))
                                .containsExactlyInAnyOrder(2, 3);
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

    @Nested
    @DisplayName("Criptografia de Dados em Repouso")
    class DataAtRestEncryption {

        @Test
        @DisplayName("Deve armazenar placa do veículo cifrada no banco e devolvê-la em texto plano via API")
        void shouldStoreVehiclePlateEncryptedAndReturnPlaintext() {
            String rawPlate = jdbcTemplate.queryForObject(
                    "SELECT plate_encrypted FROM vehicles WHERE id = ?",
                    String.class, vehicle.getId());
            then(rawPlate).isNotNull();
            then(rawPlate).isNotEqualTo("ABC1D23");
            then(crypto.decrypt(rawPlate)).isEqualTo("ABC1D23");

            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(2, ChronoUnit.HOURS), 2, BigDecimal.ZERO, false, null, null);
            var createResponse = rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class);

            then(Objects.requireNonNull(createResponse.getBody()).vehicle().plate())
                    .isEqualTo("ABC1D23");
        }

        @Test
        @DisplayName("Deve armazenar pontos de embarque cifrados no banco e devolvê-los em texto plano via API")
        void shouldStorePickupPointsEncryptedAndReturnPlaintext() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B",
                    List.of("Bloco B", "Portaria 1"),
                    Instant.now().plus(2, ChronoUnit.HOURS), 2, BigDecimal.ZERO, false, null, null);

            var createResponse = rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class);
            String rideId = Objects.requireNonNull(createResponse.getBody()).id();

            var rawPoints = jdbcTemplate.queryForList(
                    "SELECT point_name FROM ride_pickup_points WHERE ride_id = ? ORDER BY point_order",
                    String.class, rideId);
            then(rawPoints).hasSize(2);
            for (String rawPoint : rawPoints) {
                then(rawPoint).isNotIn("Bloco B", "Portaria 1");
                then(randomizedCrypto.decrypt(rawPoint)).isIn("Bloco B", "Portaria 1");
            }

            then(Objects.requireNonNull(createResponse.getBody()).pickupPoints())
                    .containsExactly("Bloco B", "Portaria 1");
        }

        @Test
        @DisplayName("Deve armazenar ponto de embarque do participante cifrado no banco e devolvê-lo em texto plano")
        void shouldStoreParticipantPickupPointEncrypted() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B",
                    List.of("Bloco B"),
                    Instant.now().plus(2, ChronoUnit.HOURS), 2, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            var seatResponse = rest.exchange("/v1/rides/" + rideId + "/request-seat", HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("Bloco B"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class);
            String participantId = Objects.requireNonNull(seatResponse.getBody()).id();

            String rawPoint = jdbcTemplate.queryForObject(
                    "SELECT pickup_point FROM ride_participants WHERE id = ?",
                    String.class, participantId);
            then(rawPoint).isNotEqualTo("Bloco B");
            then(randomizedCrypto.decrypt(rawPoint)).isEqualTo("Bloco B");
        }
    }

    @Nested
    @DisplayName("Guards de Estado da Carona")
    class RideStateGuards {

        @Test
        @DisplayName("Deve cancelar solicitações PENDING e preservar ACCEPTED ao iniciar a carona")
        void shouldCancelPendingAndPreserveAcceptedOnStart() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(20, ChronoUnit.MINUTES), 3, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            String pendingId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            String acceptedId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passenger2Token)),
                    RideParticipantResponseDTO.class).getBody()).id();
            rest.exchange("/v1/ride-participant/" + acceptedId + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            then(participantRepository.findById(pendingId).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.PENDING);
            then(participantRepository.findById(acceptedId).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.ACCEPTED);

            rest.exchange("/v1/rides/" + rideId + "/start", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            then(participantRepository.findById(pendingId).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.REJECTED);
            then(participantRepository.findById(acceptedId).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.ACCEPTED);
        }

        @Test
        @DisplayName("Deve bloquear aceite após início da carona (participação foi auto-cancelada)")
        void shouldBlockAcceptAfterRideStart() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(20, ChronoUnit.MINUTES), 3, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            String participantId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            rest.exchange("/v1/rides/" + rideId + "/start", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            var acceptResponse = rest.exchange("/v1/ride-participant/" + participantId + "/accept",
                    HttpMethod.PATCH, new HttpEntity<>(createHeaders(driverToken)), Void.class);
            then(acceptResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        @DisplayName("Deve rejeitar cancelamento de participação após início da carona")
        void shouldRejectCancelParticipationAfterRideStart() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(20, ChronoUnit.MINUTES), 3, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            String participantId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            rest.exchange("/v1/ride-participant/" + participantId + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            rest.exchange("/v1/rides/" + rideId + "/start", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            var cancelResponse = rest.exchange("/v1/ride-participant/" + participantId + "/cancel",
                    HttpMethod.PATCH, new HttpEntity<>(createHeaders(passengerToken)), Void.class);
            then(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
    }

    @Nested
    @DisplayName("Ciclo de Vida do Chat")
    class ChatLifecycle {

        @Test
        @DisplayName("Deve bloquear o chat quando a carona é finalizada")
        void shouldBlockChatWhenRideFinishes() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(20, ChronoUnit.MINUTES), 3, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            String participantId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            rest.exchange("/v1/ride-participant/" + participantId + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            var beforeFinish = conversationRepository.findByRideId(rideId);
            then(beforeFinish).isNotEmpty();
            then(beforeFinish.get(0).isBlocked()).isFalse();

            rest.exchange("/v1/rides/" + rideId + "/start", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);
            rest.exchange("/v1/rides/" + rideId + "/finish", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            var afterFinish = conversationRepository.findByRideId(rideId);
            then(afterFinish.get(0).isBlocked()).isTrue();
        }

        @Test
        @DisplayName("Deve bloquear o chat quando o passageiro cancela participação aceita")
        void shouldBlockChatWhenAcceptedParticipationCancelled() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(2, ChronoUnit.HOURS), 3, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            String participantId = Objects.requireNonNull(rest.exchange("/v1/rides/" + rideId + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            rest.exchange("/v1/ride-participant/" + participantId + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            var beforeCancel = conversationRepository.findByRideId(rideId);
            then(beforeCancel).isNotEmpty();
            then(beforeCancel.get(0).isBlocked()).isFalse();

            rest.exchange("/v1/ride-participant/" + participantId + "/cancel", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(passengerToken)), Void.class);

            var afterCancel = conversationRepository.findByRideId(rideId);
            then(afterCancel.get(0).isBlocked()).isTrue();
        }
    }

    @Nested
    @DisplayName("Rejeição de Solicitações Sobrepostas")
    class OverlappingRequests {

        @Test
        @DisplayName("Deve rejeitar PENDING em carona conflitante quando outra é aceita sequencialmente")
        void shouldRejectPendingInOverlappingRideWhenAccepted() {
            User driver2User = createUser("driver2-" + UUID.randomUUID() + "@ifride.com", Role.DRIVER);
            Driver driver2 = createDriverTo(driver2User);
            Vehicle vehicle2 = new Vehicle();
            vehicle2.setOwner(driver2);
            vehicle2.setModel("Hyundai HB20");
            vehicle2.setPlateEncrypted(crypto.encrypt("XYZ9K88"));
            vehicle2.setCapacity(4);
            vehicleRepository.save(vehicle2);
            String driver2Token = getToken(driver2User.getEmail());

            Instant baseDeparture = Instant.now().plus(2, ChronoUnit.HOURS);

            String ride1Id = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(new RideRequestDTO(vehicle.getId(), "A", "B", List.of("Ponto A"),
                            baseDeparture, 3, BigDecimal.TEN, false, null, null),
                            createHeaders(driverToken)), RideResponseDTO.class).getBody()).id();

            String ride2Id = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                    new HttpEntity<>(new RideRequestDTO(vehicle2.getId(), "A", "B", List.of("Ponto B"),
                            baseDeparture.plus(30, ChronoUnit.MINUTES), 3, BigDecimal.TEN, false, null, null),
                            createHeaders(driver2Token)), RideResponseDTO.class).getBody()).id();

            String participant1Id = Objects.requireNonNull(rest.exchange("/v1/rides/" + ride1Id + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("Ponto A"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();
            String participant2Id = Objects.requireNonNull(rest.exchange("/v1/rides/" + ride2Id + "/request-seat",
                    HttpMethod.POST,
                    new HttpEntity<>(new RideParticipantRequestDTO("Ponto B"), createHeaders(passengerToken)),
                    RideParticipantResponseDTO.class).getBody()).id();

            then(participantRepository.findById(participant1Id).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.PENDING);
            then(participantRepository.findById(participant2Id).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.PENDING);

            rest.exchange("/v1/ride-participant/" + participant1Id + "/accept", HttpMethod.PATCH,
                    new HttpEntity<>(createHeaders(driverToken)), Void.class);

            then(participantRepository.findById(participant1Id).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.ACCEPTED);
            then(participantRepository.findById(participant2Id).orElseThrow().getParticipantStatus())
                    .isEqualTo(ParticipantStatus.REJECTED);
        }
    }

    @Nested
    @DisplayName("Guards de Recorrência")
    class RecurrenceGuards {

        @Test
        @DisplayName("Deve rejeitar desativação de recorrência em carona não recorrente")
        void shouldRejectDisableRecurrenceOnNonRecurrentRide() {
            var rideRequest = new RideRequestDTO(vehicle.getId(), "A", "B", List.of(),
                    Instant.now().plus(2, ChronoUnit.HOURS), 2, BigDecimal.ZERO, false, null, null);
            String rideId = Objects.requireNonNull(rest.exchange("/v1/rides", HttpMethod.POST,
                            new HttpEntity<>(rideRequest, createHeaders(driverToken)), RideResponseDTO.class)
                    .getBody()).id();

            var response = rest.exchange("/v1/rides/" + rideId + "/disable-recurrence",
                    HttpMethod.PATCH, new HttpEntity<>(createHeaders(driverToken)), Void.class);

            then(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }
}