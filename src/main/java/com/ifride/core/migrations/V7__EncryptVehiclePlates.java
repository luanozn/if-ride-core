package com.ifride.core.migrations;

import com.ifride.core.shared.services.DeterministicEncryptorService;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

@Component
public class V7__EncryptVehiclePlates extends BaseJavaMigration {

    private final DeterministicEncryptorService crypto;

    public V7__EncryptVehiclePlates(DeterministicEncryptorService crypto) {
        this.crypto = crypto;
    }

    @Override
    public void migrate(Context context) throws Exception {
        try (Connection conn = context.getConnection()) {

            try (Statement st = conn.createStatement()) {
                st.execute("ALTER TABLE vehicles ADD COLUMN plate_encrypted VARCHAR(255)");
            }

            try (Statement sel = conn.createStatement();
                 ResultSet rs = sel.executeQuery("SELECT id, plate FROM vehicles");
                 PreparedStatement upd = conn.prepareStatement(
                         "UPDATE vehicles SET plate_encrypted = ? WHERE id = ?")) {

                while (rs.next()) {
                    String id = rs.getString("id");
                    String plate = rs.getString("plate");
                    if (plate == null) continue;

                    String normalized = plate.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
                    upd.setString(1, crypto.encrypt(normalized));
                    upd.setString(2, id);
                    upd.executeUpdate();
                }
            }

            try (Statement st = conn.createStatement()) {
                st.execute("ALTER TABLE vehicles ALTER COLUMN plate_encrypted SET NOT NULL");
                st.execute("ALTER TABLE vehicles DROP COLUMN plate");
                st.execute("DROP INDEX IF EXISTS uk_owner_plate");
                st.execute("CREATE UNIQUE INDEX uk_owner_plate ON vehicles (driver_id, plate_encrypted)");
            }
        }
    }
}