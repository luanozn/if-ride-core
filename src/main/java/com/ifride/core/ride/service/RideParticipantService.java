package com.ifride.core.ride.service;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.auth.service.UserService;
import com.ifride.core.events.ride.models.RideParticipationAcceptedEvent;
import com.ifride.core.events.ride.models.RideParticipationCancelledEvent;
import com.ifride.core.events.ride.models.RideParticipationRejectedEvent;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.RideMapper;
import com.ifride.core.ride.model.RideParticipant;
import com.ifride.core.ride.model.dto.RideParticipantRequestDTO;
import com.ifride.core.ride.model.dto.RideParticipantResponseDTO;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideParticipantRepository;
import com.ifride.core.ride.service.validators.RideParticipantValidator;
import com.ifride.core.shared.exceptions.api.ForbiddenException;
import com.ifride.core.shared.exceptions.api.NotFoundException;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RideParticipantService {

    private final RideMapper mapper;

    private final RideParticipantRepository repository;
    private final RideService rideService;
    private final RideParticipantValidator rideValidator;
    private final ApplicationEventPublisher eventPublisher;
    private final UserService userService;

    @Transactional
    public RideParticipantResponseDTO requestSeat(User author, String rideId, RideParticipantRequestDTO dto) {
        userService.lockById(author.getId());
        var ride = rideService.findById(rideId);

        rideValidator.validateRequest(author, ride, dto.pickupPoint());

        var rideParticipant = new RideParticipant();
        rideParticipant.setPassenger(author);
        rideParticipant.setRide(ride);
        rideParticipant.setPickupPoint(dto.pickupPoint());

        repository.save(rideParticipant);
        return mapper.from(rideParticipant, author);
    }

    @Transactional
    public void acceptParticipation(String participantId, String driverId) {
        String passengerId = repository.findPassengerIdById(participantId)
                .orElseThrow(() -> new NotFoundException("Solicitação não encontrada."));
        userService.lockById(passengerId);

        var participant = getById(participantId);

        var ride = participant.getRide();

        rideValidator.validateAcceptance(participant, driverId);

        String passengerName = participant.getPassenger().getName();
        String rideId = ride.getId();
        String rideDriverId = ride.getDriver().getId();
        String driverName = ride.getDriver().getUser().getName();
        Instant departureTime = ride.getDepartureTime();

        rideService.decrementAvailableSeats(ride);

        participant.setParticipantStatus(ParticipantStatus.ACCEPTED);
        repository.save(participant);

        if (rideService.getCurrentAvailableSeats(rideId) == 0) {
            rideService.updateStatus(rideId, RideStatus.FULL);
        }

        eventPublisher.publishEvent(new RideParticipationAcceptedEvent(
                passengerId,
                passengerName,
                rideId,
                rideDriverId,
                driverName,
                departureTime
        ));
    }

    @Transactional
    public void rejectParticipation(String participantId, String driverId) {
        var participant = getById(participantId);

        rideValidator.validateRejection(participant, driverId);

        participant.setParticipantStatus(ParticipantStatus.REJECTED);
        repository.save(participant);

        eventPublisher.publishEvent(new RideParticipationRejectedEvent(participant.getPassenger().getId(), participant.getRide().getId()));
    }

    @Transactional
    public void cancelParticipation(String participantId, String passengerId) {
        var participant = getById(participantId);

        rideValidator.validateCancelling(participant, passengerId);

        boolean wasAccepted = participant.getParticipantStatus() == ParticipantStatus.ACCEPTED;
        if (wasAccepted) {
            rideService.incrementAvailableSeats(participant.getRide());

            if (participant.getRide().getRideStatus() == RideStatus.FULL) {
                rideService.updateStatus(participant.getRide().getId(), RideStatus.SCHEDULED);
            }
        }

        participant.setParticipantStatus(ParticipantStatus.CANCELLED);
        repository.save(participant);

        eventPublisher.publishEvent(new RideParticipationCancelledEvent(
                participant.getRide().getDriver().getId(),
                participant.getRide().getId(),
                participant.getPassenger().getId(),
                wasAccepted
        ));
    }

    public Page<RideParticipantResponseDTO> findBy(User author, String rideId, List<ParticipantStatus> statuses, Pageable pageable) {
        var ride = rideService.findById(rideId);
        validateRequester(author, ride);

        var participants = findParticipants(rideId, statuses, pageable);
        return participants.map(participant -> mapper.from(participant, author));
    }


    public boolean existsByRideIdAndPassengerIdAndParticipantStatus(String rideId, String passengerId, List<ParticipantStatus> statuses) {
        return repository.existsByRideIdAndPassengerIdAndParticipantStatusIn(rideId, passengerId, statuses);
    }

    private void validateRequester(User author, Ride ride) {
        if(!authorHasPermissionOnRide(author, ride)) {
            throw new ForbiddenException("O usuário %s não pode solicitar os participantes desta carona.", author.getEmail());
        }
    }

    private boolean authorHasPermissionOnRide(User author, Ride ride) {
        return author.has(Role.ADMIN) || author.getId().equals(ride.getDriver().getId());
    }

    private Page<RideParticipant> findParticipants(String rideId, List<ParticipantStatus> statuses, Pageable pageable) {
        if(ObjectUtils.isEmpty(statuses)) {
            return repository.findByRideId(rideId, pageable);
        }

        return repository.findByRideIdAndParticipantStatusIn(rideId, statuses, pageable);
    }

    @Transactional(readOnly = true)
    public Page<RideParticipantResponseDTO> findMyParticipations(User author, Pageable pageable) {
        return repository.findByPassengerIdOrderByRequestedAtDesc(author.getId(), pageable)
                .map(participant -> mapper.from(participant, author));
    }

    private RideParticipant getById(String id) {
        return repository.findById(id)
                .orElseThrow(() -> new NotFoundException("Solicitação não encontrada."));
    }
}
