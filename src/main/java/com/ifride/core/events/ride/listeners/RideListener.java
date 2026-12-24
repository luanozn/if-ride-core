package com.ifride.core.events.ride.listeners;

import com.ifride.core.chat.service.ConversationService;
import com.ifride.core.events.ride.models.RideCancelledEvent;
import com.ifride.core.events.ride.models.RideFinishedEvent;
import com.ifride.core.ride.model.Ride;
import com.ifride.core.ride.model.dto.RideRequestDTO;
import com.ifride.core.ride.service.RideService;
import com.ifride.core.shared.services.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Log4j2
public class RideListener {

    private final RideService rideService;
    private final ConversationService conversationService;
    private final EmailService emailService;


    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void handleRideFinished(RideFinishedEvent event) {
        log.info("Ride finished: {}", event.rideId());
        var ride = rideService.findById(event.rideId());

        createNextRecurrencyIfNeeded(ride);
        blockChats(event.rideId());
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void handleRideCancelled(RideCancelledEvent event) {
        log.info("Ride cancelled: {}. Blocking chats...", event.rideId());

        blockChats(event.rideId());
        createNextRecurrencyIfNeeded(rideService.findById(event.rideId()));
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendRideCancelledEmails(RideCancelledEvent event) {
        for (String email : event.passengerEmails()) {
            try {
                emailService.sendRideCancelledEmail(email, event.origin(), event.destination());
                log.info("E-mail de cancelamento enviado para: {}", email);
            } catch (Exception e) {
                log.error("Falha ao enviar e-mail de cancelamento para {}", email, e);
            }
        }
    }

    private void createNextRecurrencyIfNeeded(Ride ride) {
        if (ride.isRecurrent()) {
            log.info("Creating new recurrency for ride: {}", ride.getId());
            var request = RideRequestDTO.fromRideForRecurrency(ride);
            rideService.createRide(ride.getDriver().getId(), request);
        }
    }

    private void blockChats(String rideId) {
        var conversations = conversationService.getConversationsByRide(rideId);
        for (var conversation : conversations) {
            conversation.setBlocked(true);
            conversationService.save(conversation);
        }
    }
}