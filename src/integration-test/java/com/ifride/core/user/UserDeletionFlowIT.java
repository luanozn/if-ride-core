package com.ifride.core.user;

import com.ifride.core.auth.model.dto.LoginRequestDTO;
import com.ifride.core.auth.model.dto.LoginResponseDTO;
import com.ifride.core.auth.model.entity.ActionToken;
import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.auth.model.enums.TokenType;
import com.ifride.core.auth.repository.ActionTokenRepository;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.DriverApplication;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.driver.model.enums.CnhCategory;
import com.ifride.core.driver.model.enums.DriverApplicationStatus;
import com.ifride.core.driver.repository.DriverApplicationRepository;
import com.ifride.core.driver.repository.VehicleRepository;
import com.ifride.core.shared.test.BaseIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.BDDAssertions.then;

class UserDeletionFlowIT extends BaseIT {

    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private DriverApplicationRepository driverApplicationRepository;
    @Autowired private ActionTokenRepository actionTokenRepository;

    @Test
    @DisplayName("Deve anonimizar todos os dados vinculados ao usuário ao excluir a própria conta (LGPD)")
    void shouldAnonymizeAllRelatedDataOnAccountDeletion() {
        String userEmail = "delete-" + UUID.randomUUID() + "@ifride.com";
        User user = createUser(userEmail, Role.DRIVER);
        String userId = user.getId();

        Driver driver = createDriverTo(user);

        Vehicle vehicle = new Vehicle();
        vehicle.setOwner(driver);
        vehicle.setModel("Fiat Argo");
        vehicle.setColor("Prata");
        vehicle.setCapacity(4);
        vehicle.setPlateEncrypted(crypto.encrypt("ABC1234"));
        vehicle = vehicleRepository.save(vehicle);
        String vehicleId = vehicle.getId();

        DriverApplication application = new DriverApplication();
        application.setRequester(user);
        application.setApplicationStatus(DriverApplicationStatus.APPROVED);
        application.setCnhNumberEncrypted(crypto.encrypt("12345678901"));
        application.setCnhSecurityNumberEncrypted(null);
        application.setCnhCategory(CnhCategory.B);
        application.setCnhExpiration(LocalDate.now().plusYears(5));
        application = driverApplicationRepository.save(application);
        String applicationId = application.getId();

        ActionToken actionToken = new ActionToken(
                "hash-" + UUID.randomUUID(),
                Instant.now().plus(1, ChronoUnit.HOURS),
                TokenType.EMAIL_VERIFICATION,
                user
        );
        actionTokenRepository.save(actionToken);

        String rideId = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        String conversationId = UUID.randomUUID().toString();
        String originalName = user.getName();

        jdbcTemplate.update(
                "INSERT INTO conversations (id, ride_id, driver_id, driver_name, passenger_id, passenger_name, is_blocked, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, FALSE, NOW())",
                conversationId, rideId, "other-driver-id", "Other Driver", userId, originalName
        );
        jdbcTemplate.update(
                "INSERT INTO chat_messages (id, ride_id, sender_id, sender_name, recipient_id, content, message_status, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, 'SENT', NOW())",
                messageId, rideId, userId, originalName, "other-driver-id", "Olá"
        );

        then(jdbcTemplate.queryForObject(
                "SELECT cnh_category FROM drivers WHERE id = ?", String.class, userId))
                .isEqualTo("AB");
        then(jdbcTemplate.queryForObject(
                "SELECT color FROM vehicles WHERE id = ?", String.class, vehicleId))
                .isEqualTo("Prata");
        then(jdbcTemplate.queryForObject(
                "SELECT sender_name FROM chat_messages WHERE id = ?", String.class, messageId))
                .isEqualTo(originalName);
        then(jdbcTemplate.queryForObject(
                "SELECT cnh_category FROM driver_applications WHERE id = ?", String.class, applicationId))
                .isEqualTo("B");

        String uniqueIp = "10.0."
                + ThreadLocalRandom.current().nextInt(0, 256) + "."
                + ThreadLocalRandom.current().nextInt(1, 256);

        HttpHeaders loginHeaders = new HttpHeaders();
        loginHeaders.set("X-Forwarded-For", uniqueIp);
        var loginResponse = rest.exchange("/v1/auth/login", HttpMethod.POST,
                new HttpEntity<>(new LoginRequestDTO(userEmail, "senha123"), loginHeaders),
                LoginResponseDTO.class);
        then(loginResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        String userToken = Objects.requireNonNull(loginResponse.getBody()).token();

        HttpHeaders deleteHeaders = createHeaders(userToken);
        deleteHeaders.set("X-Forwarded-For", uniqueIp);
        var deleteResponse = rest.exchange("/v1/users/me", HttpMethod.DELETE,
                new HttpEntity<>(deleteHeaders), Void.class);
        then(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        then(jdbcTemplate.queryForObject(
                "SELECT status FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("DELETED");
        then(jdbcTemplate.queryForObject(
                "SELECT name FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("Usuário Deletado");
        then(jdbcTemplate.queryForObject(
                "SELECT email FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("deleted_" + userId + "@ifride.com");

        then(jdbcTemplate.queryForObject(
                "SELECT cnh_category FROM drivers WHERE id = ?", String.class, userId))
                .isEqualTo("DELETED");
        then(jdbcTemplate.queryForObject(
                "SELECT status FROM drivers WHERE id = ?", String.class, userId))
                .isEqualTo("DELETED");

        then(jdbcTemplate.queryForObject(
                "SELECT model FROM vehicles WHERE id = ?", String.class, vehicleId))
                .isEqualTo("DELETED");
        then(jdbcTemplate.queryForObject(
                "SELECT color FROM vehicles WHERE id = ?", String.class, vehicleId))
                .isEqualTo("DELETED");
        then(jdbcTemplate.queryForObject(
                "SELECT capacity FROM vehicles WHERE id = ?", Integer.class, vehicleId))
                .isZero();

        then(jdbcTemplate.queryForObject(
                "SELECT cnh_category FROM driver_applications WHERE id = ?", String.class, applicationId))
                .isEqualTo("DELETED");
        then(jdbcTemplate.queryForObject(
                "SELECT cnh_security_number_encrypted FROM driver_applications WHERE id = ?",
                String.class, applicationId))
                .isNull();

        then(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tokens WHERE user_id = ?", Integer.class, userId))
                .isZero();

        then(jdbcTemplate.queryForObject(
                "SELECT sender_name FROM chat_messages WHERE id = ?", String.class, messageId))
                .isNotEqualTo(originalName);

        then(jdbcTemplate.queryForObject(
                "SELECT passenger_name FROM conversations WHERE id = ?", String.class, conversationId))
                .isNotEqualTo(originalName);

        var loginAfterDelete = rest.exchange("/v1/auth/login", HttpMethod.POST,
                new HttpEntity<>(new LoginRequestDTO(userEmail, "senha123"), loginHeaders),
                String.class);
        then(loginAfterDelete.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}