package com.ifride.core.ride.model;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.mapper.UserMapper;
import com.ifride.core.driver.model.dto.DriverSummaryDTO;
import com.ifride.core.driver.model.mapper.VehicleMapper;
import com.ifride.core.ride.model.dto.RideParticipantResponseDTO;
import com.ifride.core.ride.model.dto.RideResponseDTO;
import org.springframework.stereotype.Component;

@Component
public class RideMapper {

    private final UserMapper userMapper;
    private final VehicleMapper vehicleMapper;

    public RideMapper(UserMapper userMapper, VehicleMapper vehicleMapper) {
        this.userMapper = userMapper;
        this.vehicleMapper = vehicleMapper;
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
                rideParticipant.getRequestedAt()
        );
    }
}