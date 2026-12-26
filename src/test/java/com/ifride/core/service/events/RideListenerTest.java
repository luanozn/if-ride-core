package com.ifride.core.service.events;

import com.ifride.core.events.ride.listeners.RideListener;
import com.ifride.core.events.ride.models.RideCancelledEvent;
import com.ifride.core.shared.services.EmailService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RideListenerTest {

    @Mock
    private EmailService emailService;

    @InjectMocks
    private RideListener listener;

    @Test
    void shouldSendCancellationEmailsAfterRideCancellation() {
        var event = new RideCancelledEvent("ride-1", List.of("passenger@example.com"), "Origin", "Destination");

        listener.sendRideCancelledEmails(event);

        verify(emailService).sendRideCancelledEmail("passenger@example.com", "Origin", "Destination");
    }
}
