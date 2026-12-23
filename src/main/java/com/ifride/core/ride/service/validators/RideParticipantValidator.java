package com.ifride.core.ride.service.validators;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.RideParticipant;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideParticipantRepository;
import com.ifride.core.shared.exceptions.api.BadRequestException;
import com.ifride.core.shared.exceptions.api.ConflictException;
import com.ifride.core.shared.exceptions.api.ForbiddenException;
import com.ifride.core.shared.exceptions.api.PreconditionFailedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
@RequiredArgsConstructor
public class RideParticipantValidator {

    private final RideParticipantRepository rideParticipantRepository;
    private final Clock clock;

    public void validateRequest(User author, Ride ride, String pickupPoint) {
        checkActiveParticipant(ride, author);
        checkRideAvailability(ride);
        checkTimeConflict(
                author,
                ride.getDepartureTime(),
                "Conflito de horário detectado. Você já possui outra carona próxima a este horário."
        );
        checkOwnership(author, ride);
        checkPickupPointInRide(ride, pickupPoint);
        checkDepartureTime(ride.getDepartureTime());
    }

    public void validateAcceptance(RideParticipant participant, String driverId) {
        checkRiderValidating(participant, driverId);
        checkRequestNotProcessed(participant);
        checkDepartureTime(participant.getRide().getDepartureTime());
        checkRideStatusForAcceptance(participant.getRide());
        checkTimeConflict(
                participant.getPassenger(),
                participant.getRide().getDepartureTime(),
                "Conflito de horário detectado. O passageiro já foi aceito em outra carona próxima a este horário."
        );
    }

    public void validateRejection(RideParticipant participant, String driverId) {
        checkRiderValidating(participant, driverId);
        checkRequestNotProcessed(participant);
    }

    public void validateCancelling(RideParticipant participant, String passengerId) {
        checkPassengerCancelling(participant, passengerId);
        checkDepartureTime(participant.getRide().getDepartureTime());
        checkParticipantStatus(participant);
        checkRideStatusForCancellation(participant.getRide());
    }

    public void validateUserDeletion(User user) {
        checkUpcomingRides(user);
    }

    private void checkActiveParticipant(Ride ride, User author) {
        boolean alreadyRequested = rideParticipantRepository.existsByRideIdAndPassengerIdAndParticipantStatusIn(
                ride.getId(),
                author.getId(),
                List.of(ParticipantStatus.PENDING, ParticipantStatus.ACCEPTED)
        );

        if (alreadyRequested) {
            throw new ConflictException("Você já possui uma solicitação ativa para esta carona.");
        }
    }

    private void checkRideAvailability(Ride ride) {
        if (ride.getRideStatus() != RideStatus.SCHEDULED) {
            throw new ConflictException("Esta carona não está mais aceitando novas solicitações.");
        }
        if (ride.getAvailableSeats() <= 0) {
            throw new ConflictException("Esta carona já está lotada.");
        }
    }

    private void checkRideStatusForAcceptance(Ride ride) {
        if (ride.getRideStatus() != RideStatus.SCHEDULED) {
            throw new ConflictException("Não é possível aceitar passageiros em uma carona que não está agendada (Status atual: " + ride.getRideStatus() + ").");
        }
    }

    private void checkRideStatusForCancellation(Ride ride) {
        if (ride.getRideStatus() == RideStatus.FINISHED || ride.getRideStatus() == RideStatus.CANCELLED) {
            throw new ConflictException("Não é possível cancelar participação em uma carona já finalizada ou cancelada.");
        }
        if (ride.getRideStatus() == RideStatus.IN_PROGRESS) {
            throw new ConflictException("Não é possível cancelar participação em uma carona já em andamento.");
        }
    }

    private void checkTimeConflict(User user, Instant departure, String message) {
        var start = departure.minus(1, ChronoUnit.HOURS);
        var end = departure.plus(1, ChronoUnit.HOURS);
        if (rideParticipantRepository.hasConflict(user, start, end)) {
            throw new ConflictException(message);
        }
    }

    private void checkOwnership(User author, Ride ride) {
        if (ride.getDriver().getId().equals(author.getId())) {
            throw new ForbiddenException("Motorista não pode ser passageiro da própria carona.");
        }
    }

    private void checkPickupPointInRide(Ride ride, String pickupPoint) {
        if (ride.getPickupPoints().isEmpty()) return;

        if (!ride.getPickupPoints().contains(pickupPoint)) {
            throw new BadRequestException("O ponto de embarque '" + pickupPoint + "' não faz parte desta carona.");
        }
    }

    private void checkRiderValidating(RideParticipant participant, String driverId) {
        if (!participant.getRide().getDriver().getId().equals(driverId)) {
            throw new ForbiddenException("Apenas o motorista desta carona pode aceitar ou negar passageiros.");
        }
    }

    private void checkRequestNotProcessed(RideParticipant participant) {
        if (participant.getParticipantStatus() != ParticipantStatus.PENDING) {
            throw new ConflictException("Esta solicitação já foi processada, e está com o status " + participant.getParticipantStatus().name());
        }
    }

    private void checkPassengerCancelling(RideParticipant participant, String passengerId) {
        if (!participant.getPassenger().getId().equals(passengerId)) {
            throw new ForbiddenException("Você só pode cancelar a sua própria participação.");
        }
    }

    private void checkDepartureTime(Instant departureTime) {
        if (departureTime.isBefore(Instant.now(clock))) {
            throw new ConflictException("Não é possível realizar esta operação após o horário de partida da carona.");
        }
    }

    private void checkParticipantStatus(RideParticipant participant) {
        if (participant.getParticipantStatus() == ParticipantStatus.REJECTED || participant.getParticipantStatus() == ParticipantStatus.CANCELLED) {
            throw new ConflictException("Não é possível cancelar uma participação com status " + participant.getParticipantStatus());
        }
    }

    private void checkUpcomingRides(User passenger) {
        if(rideParticipantRepository.hasValidUpcomingRides(passenger, Instant.now(clock))) {
            throw new PreconditionFailedException("Não é possível realizar a operação, o usuário ainda possui participações aceitas e/ou pendentes em caronas futuras.");
        }
    }
}