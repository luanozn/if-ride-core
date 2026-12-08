package com.ifride.core.admin.service;

import com.ifride.core.admin.AdminValidator;
import com.ifride.core.auth.model.dto.RegisterRequestDTO;
import com.ifride.core.auth.model.dto.UserDto;
import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.auth.model.mapper.UserMapper;
import com.ifride.core.auth.service.UserService;
import com.ifride.core.auth.utils.UserValidator;
import com.ifride.core.shared.audit.enums.AuditAction;
import com.ifride.core.shared.audit.enums.TargetType;
import com.ifride.core.shared.audit.service.AuditLogService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserService userService;
    private final UserMapper mapper;
    private final AdminValidator adminValidator;
    private final UserValidator userValidator;
    private final AuditLogService auditLogService;

    public User registerAdmin(RegisterRequestDTO registerRequest) {
        userValidator.validateUser(registerRequest);
        User admin = mapper.userFromRegisterRequest(registerRequest, Role.ADMIN);
        admin.setEmailVerified(true);
        return this.userService.save(admin);
    }

    @Transactional
    public UserDto convertInAdmin(String userId, User author, String authorIpAddress) {
        User user = userService.findById(userId);
        if(!user.has(Role.ADMIN)) {
            user.setRole(Role.ADMIN);
            user.setEmailVerified(true);
            this.userService.save(user);
        }

        auditLogService.logAction(
                AuditAction.PROMOTE_TO_ADMIN,
                user.getId(),
                TargetType.USER,
                author.getId(),
                authorIpAddress
        );
        return this.mapper.toDto(user, author);
    }

    public Page<UserDto> findAll(String search, Pageable pageable, User author) {
        return this.userService.findAll(Role.ADMIN, search, pageable);
    }

    public void delete(String administratorId, User author) {
        adminValidator.validateNotSelfDeletion(administratorId, author);

        User user = userService.findById(administratorId);
        userService.deleteAccount(user);
    }
}
