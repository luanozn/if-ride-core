package com.ifride.core.auth.model.entity;

import java.time.LocalDate;

public interface UserRegistrationBase {
    String name();
    String email();
    String documentNumber();
    LocalDate birthDate();

}
