package com.ifride.core.service.driver.vehicle;

import com.ifride.core.auth.model.entity.User;
import com.ifride.core.auth.model.enums.Role;
import com.ifride.core.driver.model.dto.VehicleCreationDTO;
import com.ifride.core.driver.model.entity.Driver;
import com.ifride.core.driver.model.entity.Vehicle;
import com.ifride.core.driver.model.enums.CnhCategory;
import com.ifride.core.driver.model.mapper.VehicleMapper;
import com.ifride.core.driver.repository.VehicleRepository;
import com.ifride.core.driver.service.DriverService;
import com.ifride.core.driver.service.VehicleService;
import com.ifride.core.shared.exceptions.api.ConflictException;
import com.ifride.core.shared.exceptions.api.ForbiddenException;
import com.ifride.core.shared.exceptions.api.NotFoundException;
import com.ifride.core.shared.services.DeterministicEncryptorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VehicleServiceTest {

    @Mock
    private VehicleRepository repository;
    @Mock
    private DriverService driverService;
    @Mock
    private DeterministicEncryptorService crypto;

    private VehicleMapper mapper;
    private VehicleService vehicleService;

    private User author;
    private Driver driver;
    private VehicleCreationDTO dto;

    @BeforeEach
    void setUp() {
        mapper = new VehicleMapper(crypto);
        vehicleService = new VehicleService(repository, driverService, mapper);

        author = new User();
        author.setId("user-1");

        driver = new Driver();
        driver.setId("user-1");
        driver.setUser(author);
        driver.setCnhCategory(CnhCategory.AB);

        dto = new VehicleCreationDTO("Fiat Argo", "ABC1234", "Prata", 4);

        lenient().when(crypto.encrypt(anyString())).thenAnswer(inv -> "ENC:" + inv.getArgument(0));
        lenient().when(crypto.decrypt(anyString())).thenAnswer(inv -> {
            String value = inv.getArgument(0);
            return value.startsWith("ENC:") ? value.substring(4) : value;
        });
    }

    @Test
    @DisplayName("Deve salvar veículo com sucesso, cifrando a placa no banco")
    void shouldSaveVehicle() {
        given(driverService.findById("user-1")).willReturn(driver);
        given(repository.existsByOwnerIdAndPlateEncrypted(eq("user-1"), anyString())).willReturn(false);
        given(repository.save(any(Vehicle.class))).willAnswer(i -> i.getArgument(0));

        var response = vehicleService.saveBy(dto, "user-1", author);

        assertThat(response.plate()).isEqualTo("ABC1234");

        verify(repository).existsByOwnerIdAndPlateEncrypted("user-1", "ENC:ABC1234");
    }

    @Test
    @DisplayName("Deve proibir criar veículo para outro motorista")
    void shouldForbidCreatingVehicleForOthers() {
        assertThatThrownBy(() -> vehicleService.saveBy(dto, "user-2", author))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("Somente o próprio motorista");

        verify(repository, never()).existsByOwnerIdAndPlateEncrypted(anyString(), anyString());
    }

    @Test
    @DisplayName("Deve proibir placa duplicada para o mesmo motorista")
    void shouldForbidDuplicatePlate() {
        given(driverService.findById("user-1")).willReturn(driver);
        given(repository.existsByOwnerIdAndPlateEncrypted(eq("user-1"), anyString())).willReturn(true);

        assertThatThrownBy(() -> vehicleService.saveBy(dto, "user-1", author))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("já existe");
    }

    @Test
    @DisplayName("Deve normalizar a placa antes de checar duplicidade")
    void shouldNormalizePlateBeforeCheck() {
        given(driverService.findById("user-1")).willReturn(driver);
        given(repository.existsByOwnerIdAndPlateEncrypted(eq("user-1"), anyString())).willReturn(false);
        given(repository.save(any(Vehicle.class))).willAnswer(i -> i.getArgument(0));

        var dtoWithFormat = new VehicleCreationDTO("Fiat Argo", "abc-1234", "Prata", 4);
        vehicleService.saveBy(dtoWithFormat, "user-1", author);

        verify(repository).existsByOwnerIdAndPlateEncrypted("user-1", "ENC:ABC1234");
    }

    @Test
    @DisplayName("Deve retornar null ao tentar cifrar placa nula")
    void shouldReturnNullForNullPlate() {
        assertThat(mapper.encryptPlate(null)).isNull();
    }

    @Test
    @DisplayName("Deve permitir que ADMIN veja veículos de qualquer motorista")
    void shouldAllowAdminToViewVehicles() {
        User admin = new User();
        admin.setId("admin-1");
        admin.setRole(Role.ADMIN);

        Vehicle vehicle = new Vehicle();
        vehicle.setId("vehicle-1");
        vehicle.setModel("Fiat Argo");
        vehicle.setColor("Prata");
        vehicle.setCapacity(4);
        vehicle.setPlateEncrypted("ENC:ABC1234");
        vehicle.setOwner(driver);

        given(repository.findByOwnerId("user-1")).willReturn(List.of(vehicle));

        var result = vehicleService.getByOwner("user-1", admin);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).plate()).isEqualTo("ABC1234");
    }

    @Test
    @DisplayName("Deve proibir usuário comum de ver veículos de outro motorista")
    void shouldForbidNonOwnerNonAdminToViewVehicles() {
        User other = new User();
        other.setId("user-2");
        other.setRole(Role.PASSENGER);

        assertThatThrownBy(() -> vehicleService.getByOwner("user-1", other))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("Deve lançar NotFoundException quando o veículo não existe")
    void shouldThrowWhenVehicleNotFound() {
        given(repository.findById("nao-existe")).willReturn(Optional.empty());

        assertThatThrownBy(() -> vehicleService.findById("nao-existe"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("não encontrado");
    }

    @Test
    @DisplayName("Deve fazer soft delete do veículo, re-cifrando a placa com prefixo 'deleted_'")
    void shouldSoftDeleteVehicle() {
        Vehicle vehicle = new Vehicle();
        vehicle.setId("vehicle-1");
        vehicle.setModel("Fiat Argo");
        vehicle.setColor("Prata");
        vehicle.setCapacity(4);
        vehicle.setPlateEncrypted("ENC:ABC1234");
        vehicle.setOwner(driver);

        given(repository.findByOwnerId("user-1")).willReturn(List.of(vehicle));

        vehicleService.deleteByOwner("user-1");

        assertThat(vehicle.getPlateEncrypted()).isEqualTo("ENC:DELETEDVEHICLE1");
        assertThat(vehicle.getModel()).isEqualTo("DELETED");
        assertThat(vehicle.getColor()).isEqualTo("DELETED");
        assertThat(vehicle.getCapacity()).isZero();

        verify(repository).saveAllAndFlush(List.of(vehicle));
        verify(repository).deleteAll(List.of(vehicle));
    }
}