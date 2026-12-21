package com.ifride.core.ride.model;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.mapper.UserMapper;
import com.ifride.core.driver.model.dto.DriverSummaryDTO;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.driver.model.mapper.VehicleMapper;
import com.ifride.core.ride.model.dto.RideParticipantResponseDTO;
import com.ifride.core.ride.model.dto.RideRequestDTO;
import com.ifride.core.ride.model.dto.RideResponseDTO;
import com.ifride.core.shared.utils.DateTimeUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Objects;

@Component
public class RideMapper {

    private final UserMapper userMapper;
    private final VehicleMapper vehicleMapper;
    private final DateTimeUtils dateTimeUtils;

    public RideMapper(UserMapper userMapper, VehicleMapper vehicleMapper, DateTimeUtils dateTimeUtils) {
        this.userMapper = userMapper;
        this.vehicleMapper = vehicleMapper;
        this.dateTimeUtils = dateTimeUtils;
    }

    public Ride toEntity(RideRequestDTO rideRequestDTO, Driver driver, Vehicle vehicle) {
        BigDecimal finalPrice = Objects.requireNonNullElse(rideRequestDTO.price(), BigDecimal.ZERO);

        var ride = new Ride();
        ride.setDriver(driver);
        ride.setVehicle(vehicle);
        ride.setOrigin(rideRequestDTO.origin());
        ride.setDestination(rideRequestDTO.destination());
        ride.setAvailableSeats(rideRequestDTO.availableSeats());
        ride.setTotalSeats(rideRequestDTO.availableSeats());
        ride.setPickupPoints(rideRequestDTO.pickupPoints());
        ride.setDepartureTime(dateTimeUtils.getDepartureTime(rideRequestDTO));
        ride.setRecurrent(rideRequestDTO.isRecurrent());
        ride.setRecurrentDay(rideRequestDTO.recurrentDay());
        ride.setRecurrencyDeparture(rideRequestDTO.recurrencyDeparture());

        if(finalPrice.compareTo(BigDecimal.ZERO) > 0) {
            ride.setPrice(rideRequestDTO.price());
        }
        return ride;
    }

    public RideResponseDTO toDto(Ride ride) {
        if (ride == null) return null;
        return new RideResponseDTO(
                ride.getId(),
                DriverSummaryDTO.fromEntity(ride.getDriver()),
                vehicleMapper.toDTO(ride.getVehicle()),
                ride.getOrigin(),
                ride.getDestination(),
                ride.getPickupPoints(),
                ride.getAvailableSeats(),
                ride.getPrice(),
                ride.getDepartureTime(),
                ride.getRideStatus(),
                ride.isRecurrent()
        );
    }

    public RideParticipantResponseDTO from(RideParticipant rideParticipant, User requester) {
        return new RideParticipantResponseDTO(
                rideParticipant.getId(),
                this.toDto(rideParticipant.getRide()),
                userMapper.toDto(rideParticipant.getPassenger(), requester),
                rideParticipant.getParticipantStatus(),
                rideParticipant.getPickupPoint(),
                rideParticipant.getRequestedAt()
        );
    }
}