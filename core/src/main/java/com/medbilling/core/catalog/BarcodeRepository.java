package com.medbilling.core.catalog;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/** Barcodes printed on packs, linked to the item they belong to. */
public final class BarcodeRepository {
    private final Database db;
    private final Clock clock;

    public BarcodeRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** Links the code to the item, replacing any earlier link of the same code, and logs the link. */
    public void link(String code, UUID productId) {
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO barcodes (code, product_id) VALUES (?, ?)
                    ON CONFLICT (code) DO UPDATE SET product_id = excluded.product_id""")) {
                s.setString(1, code);
                s.setString(2, productId.toString());
                s.executeUpdate();
            }
            ChangeLog.record(c, Timestamps.now(clock), "barcode", code,
                    ChangeLog.fields("code", code, "productId", productId.toString()));
            return null;
        });
    }

    public Optional<UUID> findProductId(String code) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT product_id FROM barcodes WHERE code = ?")) {
                s.setString(1, code);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? Optional.of(UUID.fromString(rs.getString(1))) : Optional.<UUID>empty();
                }
            }
        });
    }

    public boolean hasCode(UUID productId) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM barcodes WHERE product_id = ? LIMIT 1")) {
                s.setString(1, productId.toString());
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }
}
