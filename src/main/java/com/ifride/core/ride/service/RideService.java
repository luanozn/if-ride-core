package com.ifride.core.ride.service;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.chat.service.ConversationService;
import com.ifride.core.driver.service.DriverService;
import com.ifride.core.driver.service.VehicleService;
import com.ifride.core.events.ride.models.RideCancelledEvent;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.RideMapper;
import com.ifride.core.ride.model.dto.RideRequestDTO;
import com.ifride.core.ride.model.dto.RideResponseDTO;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideParticipantRepository;
import com.ifride.core.ride.repository.RideRepository;
import com.ifride.core.ride.repository.specs.RideSpecs;
import com.ifride.core.ride.service.validators.RideValidator;
import com.ifride.core.shared.exceptions.api.ConflictException;
import com.ifride.core.shared.exceptions.api.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Log4j2
@Service
@RequiredArgsConstructor
public class RideService {

    private final RideRepository rideRepository;
    private final RideParticipantRepository rideParticipantRepository;
    private final ConversationService conversationService;
    private final DriverService driverService;
    private final VehicleService vehicleService;
    private final RideValidator rideValidator;
    private final RideMapper mapper;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public RideResponseDTO createRide(String driverId, RideRequestDTO rideRequestDTO) {
        var driver = driverService.findById(driverId);
        var vehicle = vehicleService.findById(rideRequestDTO.vehicleId());
        rideValidator.validateRideCreation(driver, vehicle, rideRequestDTO);

        Ride ride = mapper.toEntity(rideRequestDTO, driver, vehicle);

        ride = rideRepository.save(ride);

        return mapper.toDto(ride);
    }

    @Transactional
    public void decrementAvailableSeats(Ride ride) {
        int rowsUpdated = rideRepository.decrementAvailableSeats(ride.getId());

        if (rowsUpdated == 0) {
            throw new ConflictException("Não foi possível reservar a vaga: Carona já está lotada.");
        }
    }

    @Transactional(readOnly=true)
    public Ride findById(String id) {
        return rideRepository.findById(id).orElseThrow(() -> new NotFoundException("Carona com o ID %s não encontrada!", id));
    }

    @Transactional(readOnly=true)
    public Integer getCurrentAvailableSeats(String rideId) {
        return rideRepository.getCurrentAvailableSeats(rideId);
    }

    @Transactional(readOnly = true)
    public Page<RideResponseDTO> findAvailableRides(String origin, String destination, boolean includeFull, Instant minDepartureTime, Pageable pageable) {
        if(minDepartureTime == null) {
            minDepartureTime = Instant.now(clock);
        }

        var specs = RideSpecs.buildFindAllSpecs(origin, destination, includeFull, minDepartureTime);
        return rideRepository.findAll(specs, pageable)
                .map(mapper::toDto);
    }

    @Transactional(readOnly = true)
    public Page<RideResponseDTO> findMyRidesAsDriver(String driverId, Pageable pageable) {
        return rideRepository.findByDriverIdOrderByDepartureTimeDesc(driverId, pageable)
                .map(mapper::toDto);
    }

    @Transactional
    public void updateStatus(String rideId, RideStatus newStatus) {
        rideRepository.updateStatus(rideId, newStatus);
    }

    @Transactional
    public void startRide(String rideId, User requester) {
        Ride ride = findById(rideId);
        rideValidator.validateRideUpdate(ride, requester,RideStatus.IN_PROGRESS);

        updateStatus(rideId, RideStatus.IN_PROGRESS);
        rideParticipantRepository.cancelPendingByRideId(rideId);
    }

    @Transactional
    public void finishRide(String rideId, User requester) {
        Ride ride = findById(rideId);
        rideValidator.validateRideUpdate(ride, requester,RideStatus.FINISHED);

        var driverId = ride.getDriver().getId();
        var nextRecurrencyRequest = ride.isRecurrent()
                ? RideRequestDTO.fromRideForRecurrency(ride)
                : null;

        updateStatus(rideId, RideStatus.FINISHED);
        conversationService.blockConversationsForRide(rideId);
        if(nextRecurrencyRequest != null) {
            createNextRecurrencyIfNeeded(rideId, driverId, nextRecurrencyRequest);
        }
    }

    @Transactional
    public void incrementAvailableSeats(Ride ride) {
        int rowsUpdated = rideRepository.incrementAvailableSeats(ride.getId());
        if (rowsUpdated == 0) {
            throw new ConflictException("Não foi possível devolver a vaga: Limite do veículo atingido.");
        }
    }

    @Transactional
    public void disableRecurrence(String rideId, User requester) {
        Ride ride = findById(rideId);
        rideValidator.validateDisableRecurrence(ride, requester);
        ride.setRecurrent(false);
        rideRepository.save(ride);
    }

    @Transactional
    public boolean driverHasValidUpcomingRides(String driverId) {
        return rideRepository.driverHasValidUpcomingRides(driverId, Instant.now(clock));
    }

    @Transactional
    public void cancelRide(String rideId, User requester) {
        Ride ride = rideRepository.findByIdForUpdate(rideId)
                .orElseThrow(() -> new NotFoundException("Carona com o ID %s não encontrada!", rideId));

        rideValidator.validateRideCancellation(ride, requester);

        var activeParticipants = rideParticipantRepository.findByRideIdAndParticipantStatusIn(
                rideId,
                java.util.List.of(ParticipantStatus.PENDING, ParticipantStatus.ACCEPTED),
                Pageable.unpaged()
        );

        var emails = activeParticipants.stream()
                .map(p -> p.getPassenger().getEmail())
                .toList();

        String driverId = ride.getDriver().getId();
        var nextRecurrencyRequest = ride.isRecurrent()
                ? RideRequestDTO.fromRideForRecurrency(ride)
                : null;

        updateStatus(rideId, RideStatus.CANCELLED);
        rideParticipantRepository.cancelAllActiveParticipantsByRideId(rideId);
        conversationService.blockConversationsForRide(rideId);

        if(nextRecurrencyRequest != null) {
            createNextRecurrencyIfNeeded(rideId, driverId, nextRecurrencyRequest);
        }

        eventPublisher.publishEvent(new RideCancelledEvent(rideId, emails, ride.getOrigin(), ride.getDestination()));
    }

    private void createNextRecurrencyIfNeeded(String rideId, String driverId, RideRequestDTO request) {
        if (request.isRecurrent()) {
            try {
                createRide(driverId, request);
            } catch (Exception e) {
                log.warn("Falha ao criar recorrência para a carona {}. Cancelamento/finalização prossegue.", rideId, e);
            }
        }
    }

    public boolean isDriverOfRide(String userId, String rideId) {
        return rideRepository.isDriverOfRide(userId, rideId);
    }
}
