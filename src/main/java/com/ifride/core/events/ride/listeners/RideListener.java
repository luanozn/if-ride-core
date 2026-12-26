package com.ifride.core.events.ride.listeners;

import com.ifride.core.events.ride.models.RideCancelledEvent;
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

    private final EmailService emailService;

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
}