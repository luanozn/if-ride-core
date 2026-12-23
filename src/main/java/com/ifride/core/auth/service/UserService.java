package com.ifride.core.auth.service;

import com.ifride.core.auth.model.dto.UserDto;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.auth.model.mapper.UserMapper;
import com.ifride.core.auth.repository.specs.UserSpecs;
import com.ifride.core.auth.utils.UserValidator;
import com.ifride.core.events.user.model.UserDeletedEvent;
import com.ifride.core.shared.exceptions.api.NotFoundException;
import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.repository.UserRepository;
import com.ifride.core.shared.services.DeterministicEncryptorService;
import lombok.AllArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;


@Service
@AllArgsConstructor
public class UserService {

    private final UserRepository repository;
    private final DeterministicEncryptorService cryptoService;
    private final ApplicationEventPublisher eventPublisher;
    private final UserValidator validator;
    private final UserMapper mapper;

    public User findById(String id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Usuário %s não encontrado", id));
    }

    public User findByEmail(String email) {
        return repository.findByEmail(email).orElseThrow(() -> new NotFoundException("Usuário %s não encontrado", email));
    }

    public User save(User user) {
        return repository.save(user);
    }

    public User updateUserRole(User user, Role newRole) {
        user.setRole(newRole);

        return save(user);
    }

    @Transactional
    public User lockById(String id){
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Usuário %s não encontrado", id));
    }

    @Transactional
    public void deleteAccount(User author) {
        User user = repository.findById(author.getId())
                .orElseThrow(() -> new NotFoundException("Usuário %s não encontrado", author.getId()));

        validator.validateDeletion(user);

        user.setEmail("deleted_" + user.getId() + "@ifride.com");
        user.setName("Usuário Deletado");
        user.setBirthDate(LocalDate.of(1900, 1, 1));
        user.setPassword("INVALIDATED_BY_DELETE");
        user.setCpfEncrypted(cryptoService.encrypt(user.getId()));

        repository.saveAndFlush(user);
        repository.delete(user);

        eventPublisher.publishEvent(new UserDeletedEvent(user.getId()));
    }

    public Page<UserDto> findAll(Role role, String search, Pageable pageable) {
        return repository.findAll(UserSpecs.buildSearchSpec(search, role), pageable).map(mapper::toListItem);
    }
}
