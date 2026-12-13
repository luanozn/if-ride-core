package com.ifride.core.chat.repository;

import com.ifride.core.chat.model.entity.ChatMessage;
import com.ifride.core.chat.model.enums.MessageStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, String> {

    @Query("""
    SELECT m FROM ChatMessage m
    WHERE m.rideId = :rideId
    AND (m.senderId = :userId OR m.recipientId = :userId)
    ORDER BY m.createdAt ASC
   """)
    List<ChatMessage> findVisibleMessagesByRideId(@Param("rideId") String rideId, @Param("userId") String userId);

    @Modifying
    @Query("UPDATE ChatMessage m SET m.senderName = 'Usuário Deletado' WHERE m.senderId = :userId")
    void anonymizeSenderName(@Param("userId") String userId);

    long countByRideIdAndRecipientIdAndMessageStatusNot(
            String rideId, String recipientId, MessageStatus messageStatus);

    @Query("""
        SELECT m.rideId, COUNT(m)
        FROM ChatMessage m
        WHERE m.recipientId = :userId
        AND m.messageStatus <> com.ifride.core.chat.model.enums.MessageStatus.READ
        GROUP BY m.rideId
    """)
    List<Object[]> countUnreadMessagesByRideIdForUser(@Param("userId") String userId);
}
