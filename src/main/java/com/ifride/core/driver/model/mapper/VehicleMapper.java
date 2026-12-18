package com.ifride.core.driver.model.mapper;

import com.ifride.core.driver.model.dto.DriverSummaryDTO;
import com.ifride.core.driver.model.dto.VehicleCreationDTO;
import com.ifride.core.driver.model.dto.VehicleResponseDTO;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.shared.services.DeterministicEncryptorService;
import org.springframework.stereotype.Component;

@Component
public class VehicleMapper {

    private final DeterministicEncryptorService crypto;

    public VehicleMapper(DeterministicEncryptorService crypto) {
        this.crypto = crypto;
    }

    public Vehicle toEntity(VehicleCreationDTO dto, Driver driver) {
        Vehicle v = new Vehicle();
        v.setOwner(driver);
        v.setModel(dto.model());
        v.setColor(dto.color());
        v.setCapacity(dto.capacity());

        v.setPlateEncrypted(encryptPlate(dto.plate()));
        return v;
    }

    public VehicleResponseDTO toDTO(Vehicle v) {
        return new VehicleResponseDTO(
                v.getId(),
                v.getModel(),
                crypto.decrypt(v.getPlateEncrypted()),
                v.getColor(),
                DriverSummaryDTO.fromEntity(v.getOwner())
        );
    }

    public String encryptPlate(String plate) {
        if (plate == null) return null;
        String normalized = plate.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        return crypto.encrypt(normalized);
    }
}