package com.ifride.core.events.ride.models;

import java.util.List;

public record RideCancelledEvent(
        String rideId,
        List<String> passengerEmails,
        String origin,
        String destination
) {}