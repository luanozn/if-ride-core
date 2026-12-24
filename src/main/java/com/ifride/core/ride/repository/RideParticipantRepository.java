package com.ifride.core.ride.repository;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.ride.model.RideParticipant;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.shared.model.enums.Status;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface RideParticipantRepository extends JpaRepository<RideParticipant, String> {


    @Query("""
    SELECT COUNT(rp) > 0
    FROM RideParticipant rp
    WHERE rp.passenger = :passenger
    AND rp.participantStatus = com.ifride.core.ride.model.enums.ParticipantStatus.ACCEPTED
    AND rp.ride.rideStatus NOT IN (
        com.ifride.core.ride.model.enums.RideStatus.FINISHED,
        com.ifride.core.ride.model.enums.RideStatus.CANCELLED
    )
    AND rp.ride.departureTime BETWEEN :startTime AND :endTime
""")
    boolean hasConflict(@Param("passenger") User passenger,
                        @Param("startTime") Instant startTime,
                        @Param("endTime") Instant endTime);

    @Query("""
        SELECT COUNT(rp) > 0
        FROM RideParticipant rp
        WHERE rp.passenger = :passenger
        AND rp.status = 'ACTIVE'
        AND rp.ride.status = 'ACTIVE'
        AND rp.participantStatus IN (
            com.ifride.core.ride.model.enums.ParticipantStatus.ACCEPTED,
            com.ifride.core.ride.model.enums.ParticipantStatus.PENDING
        )
        AND (
            rp.ride.rideStatus = com.ifride.core.ride.model.enums.RideStatus.IN_PROGRESS
            OR (
                rp.ride.rideStatus IN (
                    com.ifride.core.ride.model.enums.RideStatus.SCHEDULED,
                    com.ifride.core.ride.model.enums.RideStatus.FULL
                )
                AND rp.ride.departureTime > :now
            )
        )
    """)
    boolean hasValidUpcomingRides(@Param("passenger") User passenger, @Param("now") Instant now);

    @Modifying
    @Transactional
    @Query("""
        UPDATE RideParticipant rp
        SET rp.participantStatus = com.ifride.core.ride.model.enums.ParticipantStatus.REJECTED
        WHERE rp.passenger.id = :passengerId
        AND rp.ride.id != :acceptedRideId
        AND rp.participantStatus = com.ifride.core.ride.model.enums.ParticipantStatus.PENDING
        AND rp.ride.departureTime BETWEEN :startTime AND :endTime
    """)
    void rejectOverlappingRequests(
            @Param("passengerId") String passengerId,
            @Param("acceptedRideId") String acceptedRideId,
            @Param("startTime") Instant startTime,
            @Param("endTime") Instant endTime
    );

    boolean existsByRideIdAndPassengerIdAndParticipantStatusIn(
            String rideId,
            String passengerId,
            Collection<ParticipantStatus> statuses
    );

    @Modifying
    @Query("""
        UPDATE RideParticipant rp
        SET rp.participantStatus = com.ifride.core.ride.model.enums.ParticipantStatus.CANCELLED
        WHERE rp.ride.id = :rideId
        AND rp.participantStatus IN (
            com.ifride.core.ride.model.enums.ParticipantStatus.PENDING,
            com.ifride.core.ride.model.enums.ParticipantStatus.ACCEPTED
        )
    """)
    void cancelAllActiveParticipantsByRideId(@Param("rideId") String rideId);

    @Query("SELECT rp.passenger.id FROM RideParticipant rp WHERE rp.id = :id")
    Optional<String> findPassengerIdById(@Param("id") String id);

    @Modifying
    @Query("""
    UPDATE RideParticipant rp
    SET rp.participantStatus = com.ifride.core.ride.model.enums.ParticipantStatus.REJECTED
    WHERE rp.ride.id = :rideId
    AND rp.participantStatus = com.ifride.core.ride.model.enums.ParticipantStatus.PENDING
""")
    int cancelPendingByRideId(@Param("rideId") String rideId);

    Page<RideParticipant> findByRideIdAndParticipantStatusIn(String rideId, List<ParticipantStatus> statuses, Pageable pageable);

    Page<RideParticipant> findByRideId(String rideId, Pageable pageable);

    Page<RideParticipant> findByPassengerIdOrderByRequestedAtDesc(String passengerId, Pageable pageable);

    List<ParticipantStatus> status(Status status);
}
