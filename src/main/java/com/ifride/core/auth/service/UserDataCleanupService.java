package com.ifride.core.auth.service;

import com.ifride.core.auth.repository.ActionTokenRepository;
import com.ifride.core.chat.repository.ChatMessageRepository;
import com.ifride.core.chat.repository.ConversationRepository;
import com.ifride.core.driver.model.entity.DriverApplication;
import com.ifride.core.driver.model.enums.CnhCategory;
import com.ifride.core.driver.repository.DriverApplicationRepository;
import com.ifride.core.driver.service.DriverService;
import com.ifride.core.driver.service.VehicleService;
import com.ifride.core.shared.services.DeterministicEncryptorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Log4j2
public class UserDataCleanupService {

    private final DriverService driverService;
    private final VehicleService vehicleService;
    private final ActionTokenRepository actionTokenRepository;
    private final DriverApplicationRepository driverApplicationRepository;
    private final DeterministicEncryptorService crypto;
    private final ChatMessageRepository chatMessageRepository;
    private final ConversationRepository conversationRepository;

    @Transactional
    public void cleanup(String userId) {
        log.info("Deletando dados de motorista vinculados ao usuário {}", userId);
        driverService.deleteIfPresent(userId);
        log.info("Deletando dados de veículos vinculados ao usuário {}", userId);
        vehicleService.deleteByOwner(userId);
        log.info("Deletando tokens vinculados ao usuário {}", userId);
        actionTokenRepository.deleteAllByUserId(userId);
        log.info("Deletando aplicações de motorista vinculados ao usuário {}", userId);
        deleteDriverApplications(userId);

        log.info("Anonimizando nomes nas mensagens enviadas pelo usuário {}", userId);
        chatMessageRepository.anonymizeSenderName(userId);

        log.info("Anonimizando conversas em que o usuário {} participa", userId);
        conversationRepository.anonymizeNames(userId);
    }

    private void deleteDriverApplications(String userId) {
        List<DriverApplication> applications = driverApplicationRepository.findByUserId(userId);
        if (applications.isEmpty()) {
            return;
        }

        applications.forEach(application -> {
            application.setCnhNumberEncrypted(crypto.encrypt(UUID.randomUUID().toString()));
            application.setCnhSecurityNumberEncrypted(null);
            application.setCnhCategory(CnhCategory.DELETED);
            application.setCnhExpiration(LocalDate.of(1900, 1, 1));
        });

        driverApplicationRepository.saveAllAndFlush(applications);
        driverApplicationRepository.deleteAll(applications);
    }
}
