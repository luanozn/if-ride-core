package com.ifride.core.ride.model;

import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.ride.model.enums.RideStatus;
import com.ifride.core.shared.model.BaseEntity;
import com.ifride.core.shared.services.RandomizedStringConverter;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;

@EqualsAndHashCode(callSuper = true)
@Entity
@Table(name = "rides")
@Data
public class Ride extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "driver_id")
    private Driver driver;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name="vehicle_id")
    private Vehicle vehicle;

    @Column(name = "available_seats")
    private int availableSeats;

    @Column(name = "total_seats")
    private int totalSeats;

    private String origin;
    private String destination;

    @Column(name = "departure_time")
    private Instant departureTime;

    @Column(name = "is_recurrent")
    private boolean isRecurrent = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "recurrent_day")
    private DayOfWeek recurrentDay;

    @Column(name="recurrency_departure")
    private LocalTime recurrencyDeparture;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RideStatus rideStatus = RideStatus.SCHEDULED;

    @ElementCollection
    @CollectionTable(name = "ride_pickup_points", joinColumns = @JoinColumn(name = "ride_id"))
    @OrderColumn(name = "point_order")
    @Column(name = "point_name", nullable = false)
    @Convert(converter = RandomizedStringConverter.class)
    private List<String> pickupPoints = new ArrayList<>();

    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal price = BigDecimal.ZERO;
}
