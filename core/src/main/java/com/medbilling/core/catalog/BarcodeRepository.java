package com.medbilling.core.catalog;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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

    /** The codes linked to the item, in order. */
    public List<String> codesFor(UUID productId) {
        return db.query(c -> {
            List<String> codes = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT code FROM barcodes WHERE product_id = ? ORDER BY code")) {
                s.setString(1, productId.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        codes.add(rs.getString(1));
                    }
                }
            }
            return codes;
        });
    }

    /**
     * Removes the code's link, so scanning it asks again which item it is, and logs it as change kind
     * {@code barcode-unlink}; false when the code was not linked.
     */
    public boolean unlink(String code) {
        return db.inTransaction(c -> {
            String productId;
            try (PreparedStatement s = c.prepareStatement("SELECT product_id FROM barcodes WHERE code = ?")) {
                s.setString(1, code);
                try (ResultSet rs = s.executeQuery()) {
                    if (!rs.next()) {
                        return false;
                    }
                    productId = rs.getString(1);
                }
            }
            try (PreparedStatement s = c.prepareStatement("DELETE FROM barcodes WHERE code = ?")) {
                s.setString(1, code);
                s.executeUpdate();
            }
            ChangeLog.record(c, Timestamps.now(clock), "barcode-unlink", code,
                    ChangeLog.fields("code", code, "productId", productId));
            return true;
        });
    }
}
