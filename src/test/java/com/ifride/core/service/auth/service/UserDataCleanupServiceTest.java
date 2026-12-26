package com.ifride.core.service.auth.service;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.ifride.core.auth.repository.ActionTokenRepository;
import com.ifride.core.auth.service.UserDataCleanupService;
import com.ifride.core.chat.repository.ChatMessageRepository;
import com.ifride.core.chat.repository.ConversationRepository;
import com.ifride.core.driver.model.entity.DriverApplication;
import com.ifride.core.driver.model.enums.CnhCategory;
import com.ifride.core.driver.repository.DriverApplicationRepository;
import com.ifride.core.driver.service.DriverService;
import com.ifride.core.driver.service.VehicleService;
import com.ifride.core.shared.services.DeterministicEncryptorService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;

@ExtendWith(MockitoExtension.class)
class UserDataCleanupServiceTest {

    @Mock private DriverService driverService;
    @Mock private VehicleService vehicleService;
    @Mock private ActionTokenRepository actionTokenRepository;
    @Mock private DriverApplicationRepository driverApplicationRepository;
    @Mock private DeterministicEncryptorService crypto;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private ConversationRepository conversationRepository;

    @InjectMocks private UserDataCleanupService cleanupService;

    @Test
    @DisplayName("Limpa os dados vinculados e anonimiza o chat durante a exclusão")
    void cleanupRemovesAssociatedDataAndAnonymizesChat() {
        String userId = "user-1";
        var application = new DriverApplication();
        application.setCnhNumberEncrypted("old-number");
        application.setCnhSecurityNumberEncrypted("old-security-number");
        application.setCnhCategory(CnhCategory.B);
        application.setCnhExpiration(LocalDate.of(2030, 1, 1));

        given(driverApplicationRepository.findByUserId(userId)).willReturn(List.of(application));
        given(crypto.encrypt(anyString())).willReturn("anonymized-number");

        cleanupService.cleanup(userId);

        verify(driverService).deleteIfPresent(userId);
        verify(vehicleService).deleteByOwner(userId);
        verify(actionTokenRepository).deleteAllByUserId(userId);
        verify(driverApplicationRepository).saveAllAndFlush(List.of(application));
        verify(driverApplicationRepository).deleteAll(List.of(application));
        verify(chatMessageRepository).anonymizeSenderName(userId);
        verify(conversationRepository).anonymizeNames(userId);
        assertThat(application.getCnhNumberEncrypted()).isEqualTo("anonymized-number");
        assertThat(application.getCnhSecurityNumberEncrypted()).isNull();
        assertThat(application.getCnhCategory()).isEqualTo(CnhCategory.DELETED);
        assertThat(application.getCnhExpiration()).isEqualTo(LocalDate.of(1900, 1, 1));
    }
}
