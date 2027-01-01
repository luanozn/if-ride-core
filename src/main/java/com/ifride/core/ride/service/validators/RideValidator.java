package com.ifride.core.ride.service.validators;


import com.ifride.core.auth.model.entity.User;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.dto.RideRequestDTO;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.ride.repository.RideRepository;
import com.ifride.core.shared.exceptions.api.BadRequestException;
import com.ifride.core.shared.exceptions.api.ConflictException;
import com.ifride.core.shared.exceptions.api.ForbiddenException;
import com.ifride.core.shared.utils.DateTimeUtils;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;


@Component
@RequiredArgsConstructor
public class RideValidator {

    private final RideRepository rideRepository;
    private final DateTimeUtils dateTimeUtils;
    private final Clock clock;

    public void validateRideCancellation(Ride ride, User requester) {
        checkOwnership(ride, requester);

        if (ride.getRideStatus() != RideStatus.SCHEDULED && ride.getRideStatus() != RideStatus.FULL) {
            throw new BadRequestException("Não é possível cancelar uma carona com o status " + ride.getRideStatus());
        }
    }

    public void validateRideUpdate(Ride ride, User requester, RideStatus newStatus) {
        checkOwnership(ride, requester);
        checkStatus(ride, newStatus);
        if (newStatus == RideStatus.IN_PROGRESS) {
            checkRideStartUnicity(ride);
            checkMinimumDepartureTime(ride);
        }
    }

    public void validateRideCreation(Driver driver, Vehicle vehicle, RideRequestDTO rideRequest) {
        checkRecurrency(rideRequest);
        checkVehicleBelongsToDriver(vehicle, driver);
        checkDepartureTime(rideRequest);
        checkCapacity(rideRequest, vehicle);
        checkOverlap(driver, dateTimeUtils.getDepartureTime(rideRequest));
    }

    private void checkVehicleBelongsToDriver(Vehicle vehicle, Driver driver) {
        if(!vehicle.getOwner().getId().equals(driver.getId())) {
            throw new ForbiddenException("O veículo %s não pertence ao usuário %s", vehicle.getModel(), driver.getUser().getEmail());
        }
    }

    private void checkOverlap(Driver driver, Instant newDeparture) {
        Instant start = newDeparture.minus(1, ChronoUnit.HOURS);
        Instant end = newDeparture.plus(1, ChronoUnit.HOURS);

        if (rideRepository.existsOverlap(driver.getId(), start, end)) {
            throw new ConflictException("Conflito de Horário! Você já possui uma carona agendada próxima a este horário.");
        }

        List<Ride> recurrents = rideRepository.findActiveRecurrentsByDriver(driver.getId());
        for (Ride recurrent : recurrents) {
            if (matchesRecurrentPattern(recurrent, newDeparture)) {
                throw new ConflictException(
                        "Conflito de Horário com sua recorrência de %s às %s. " +
                                "Desative a recorrência ou ajuste o horário antes de criar esta carona.",
                        recurrent.getRecurrentDay(),
                        recurrent.getRecurrencyDeparture()
                );
            }
        }
    }

    private boolean matchesRecurrentPattern(Ride recurrent, Instant candidate) {
        ZoneId zone = clock.getZone();

        LocalDate recurrentDate = recurrent.getDepartureTime().atZone(zone).toLocalDate();
        LocalTime recurrentTime = recurrent.getDepartureTime().atZone(zone).toLocalTime();
        DayOfWeek recurrentDow = recurrentDate.getDayOfWeek();

        LocalDate candidateDate = candidate.atZone(zone).toLocalDate();
        LocalTime candidateTime = candidate.atZone(zone).toLocalTime();
        DayOfWeek candidateDow = candidateDate.getDayOfWeek();

        long recurrentSec = recurrentTime.toSecondOfDay();
        long candidateSec = candidateTime.toSecondOfDay();

        if (candidateDow == recurrentDow) {
            return Math.abs(candidateSec - recurrentSec) < 3600;
        }
        if (candidateDow == recurrentDow.plus(1)) {
            return (86400 + candidateSec) - recurrentSec < 3600;
        }
        if (candidateDow == recurrentDow.minus(1)) {
            return (86400 + recurrentSec) - candidateSec < 3600;
        }
        return false;
    }

    private void checkDepartureTime(RideRequestDTO rideRequest) {
        Instant currentDepartureTime = dateTimeUtils.getDepartureTime(rideRequest);
        if (currentDepartureTime.isBefore(Instant.now(clock))) {
            throw new ForbiddenException("A data de partida não pode ser no passado.");
        }
    }

    private void checkCapacity(RideRequestDTO rideRequest, Vehicle vehicle) {
        if (rideRequest.availableSeats() > vehicle.getCapacity()) {
            throw new ConflictException("O número de vagas excede a capacidade do veículo (%d).", vehicle.getCapacity());
        }
    }

    private void checkRecurrency(RideRequestDTO rideRequest) {
        if(rideRequest.isRecurrent() && Objects.isNull(rideRequest.recurrentDay())) {
            throw new BadRequestException("O dia da semana é obrigatório quando a carona é recorrente!");
        }

        if(rideRequest.isRecurrent() && Objects.isNull(rideRequest.recurrencyDeparture())) {
            throw new BadRequestException("O horário de partida é obrigatório quando a carona é recorrente!");
        }

        if(!rideRequest.isRecurrent() && Objects.isNull(rideRequest.departureTime())) {
            throw new BadRequestException("A data de partida é obrigatória se a carona não é recorrente!");
        }
    }

    public void validateDisableRecurrence(Ride ride, User requester) {
        checkOwnership(ride, requester);
        if (!ride.isRecurrent()) {
            throw new BadRequestException("Esta carona não é recorrente.");
        }
        if (ride.getRideStatus() == RideStatus.FINISHED || ride.getRideStatus() == RideStatus.CANCELLED) {
            throw new BadRequestException("Não é possível alterar uma carona já finalizada ou cancelada.");
        }
    }

    private void checkOwnership(Ride ride, User requester) {
        if(!ride.getDriver().getId().equals(requester.getId())) {
            throw new ForbiddenException("Somente o motorista da carona pode realizar esta ação!");
        }
    }

    private void checkStatus(Ride ride, RideStatus newStatus) {
        if(ride.getRideStatus().equals(newStatus)) {
            throw new BadRequestException("A carona já está no status requisitado!");
        }

        if (ride.getRideStatus() == RideStatus.CANCELLED) {
            throw new BadRequestException("Não é possível alterar o status de uma carona CANCELADA!");
        }

        if(newStatus.equals(RideStatus.FINISHED) && !ride.getRideStatus().equals(RideStatus.IN_PROGRESS)) {
            throw new BadRequestException("Não é possível finalizar uma carona não iniciada!");
        }

        if(ride.getRideStatus().equals(RideStatus.FINISHED)) {
            throw new BadRequestException("Não é possível alterar o status de uma carona FINALIZADA!");
        }
    }

    private void checkRideStartUnicity(Ride ride) {
        boolean driverHasRidesInProgress = rideRepository.existsByDriverIdAndRideStatus(ride.getDriver().getId(), RideStatus.IN_PROGRESS);

        if(driverHasRidesInProgress) {
            throw new ConflictException("O motorista já possui uma carona em andamento!");
        }
    }

    private void checkMinimumDepartureTime(Ride ride) {
        Instant now = Instant.now(clock);
        Instant allowedStartTime = ride.getDepartureTime().minus(30, ChronoUnit.MINUTES);

        if (now.isBefore(allowedStartTime)) {
            throw new ConflictException("A carona só pode ser iniciada 30 minutos antes da partida.");
        }
    }
}
