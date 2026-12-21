package com.ifride.core.shared.services;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

@Component
@Converter
public class RandomizedStringConverter implements AttributeConverter<String, String> {
    private final RandomizedEncryptorService crypto;

    public RandomizedStringConverter(RandomizedEncryptorService crypto) {
        this.crypto = crypto;
    }

    @Override public String convertToDatabaseColumn(String attribute) {
        return attribute == null ? null : crypto.encrypt(attribute);
    }
    @Override public String convertToEntityAttribute(String dbData) {
        return dbData == null ? null : crypto.decrypt(dbData);
    }
}