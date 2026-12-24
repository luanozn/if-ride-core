package com.ifride.core.chat.utils;

import com.ifride.core.chat.model.entity.Conversation;
import com.ifride.core.ride.model.enums.ParticipantStatus;
import com.ifride.core.ride.service.RideParticipantService;
import com.ifride.core.ride.service.RideService;
import com.ifride.core.shared.exceptions.api.ForbiddenException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatValidator {

    private final RideParticipantService participantService;
    private final RideService rideService;

    public void validate(String rideId, String senderId, String recipientId) {
        validateUserInRide(rideId, senderId);
        validatePair(rideId, senderId, recipientId);
    }

    public void validateUserInRide(String rideId, String senderId) {
        boolean isParticipant = participantService
                .existsByRideIdAndPassengerIdAndParticipantStatus(rideId, senderId, List.of(ParticipantStatus.ACCEPTED, ParticipantStatus.CANCELLED));
        boolean isDriver = rideService.isDriverOfRide(senderId, rideId);

        if (!isParticipant && !isDriver) {
            throw new ForbiddenException("Você não tem permissão para acessar o chat desta carona.");
        }
    }

    private void validatePair(String rideId, String senderId, String recipientId) {
        boolean senderIsDriver = rideService.isDriverOfRide(senderId, rideId);
        boolean recipientIsDriver = rideService.isDriverOfRide(recipientId, rideId);
        if (senderIsDriver == recipientIsDriver) {
            throw new ForbiddenException("O chat privado é permitido apenas entre o motorista e um passageiro.");
        }
    }

    public void validateConversation(Conversation conversation) {
        if(conversation.isBlocked()) {
            throw new ForbiddenException("Esta conversa já foi encerrada!");
        }
    }
}
