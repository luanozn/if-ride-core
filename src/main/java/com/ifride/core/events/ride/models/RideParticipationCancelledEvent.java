package com.ifride.core.events.ride.models;

public record RideParticipationCancelledEvent(String driverId, String rideId, String passengerId, boolean hadConversation) {}
