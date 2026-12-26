package com.ifride.core.auth.service;

import com.ifride.core.auth.model.dto.RegisterRequestDTO;
import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.auth.model.mapper.UserMapper;
import com.ifride.core.auth.repository.UserRepository;
import com.ifride.core.auth.utils.UserValidator;
import com.ifride.core.events.user.model.UserRegisteredEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository repository;
    private final UserMapper userMapper;
    private final UserValidator userValidator;
    private final EmailVerificationTokenService emailVerificationTokenService;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public User register(RegisterRequestDTO registerRequest) {
        userValidator.validateUser(registerRequest);

        var saved = repository.save(userMapper.userFromRegisterRequest(registerRequest, Role.PASSENGER));
        emailVerificationTokenService.generateTokenAndSendEmail(saved);
        eventPublisher.publishEvent(new UserRegisteredEvent(saved.getId()));

        return saved;
    }
}
