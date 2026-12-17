package com.medbilling.core.stock;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Sequences;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.money.Money;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stored batches and their stock. */
public final class BatchRepository {
    private static final String COLUMNS =
            "id, short_code, product_id, batch_no, expiry, mrp_paise, purchase_rate_paise, units_in_stock";

    private final Database db;
    private final Clock clock;

    public BatchRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** Stores a new batch with the next sticker code ({@code MB0000001}). */
    public Batch insert(UUID productId, String batchNo, YearMonth expiry, Money mrp, Money purchaseRate, int units) {
        return db.inTransaction(c -> {
            String shortCode = String.format("MB%07d", Sequences.next(c, "sticker"));
            Batch batch = new Batch(UUID.randomUUID(), shortCode, productId, batchNo, expiry, mrp, purchaseRate, units);
            try (PreparedStatement s = c.prepareStatement("INSERT INTO batches (" + COLUMNS
                    + ", updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                s.setString(1, batch.id().toString());
                s.setString(2, shortCode);
                s.setString(3, productId.toString());
                s.setString(4, batchNo);
                s.setString(5, expiry.toString());
                s.setLong(6, mrp.paise());
                s.setLong(7, purchaseRate.paise());
                s.setInt(8, units);
                s.setString(9, now());
                s.executeUpdate();
            }
            return batch;
        });
    }

    public Optional<Batch> findById(UUID id) {
        return one("SELECT " + COLUMNS + " FROM batches WHERE id = ?", id.toString(), null);
    }

    public Optional<Batch> findByShortCode(String shortCode) {
        return one("SELECT " + COLUMNS + " FROM batches WHERE short_code = ?", shortCode, null);
    }

    public Optional<Batch> findByProductAndBatchNo(UUID productId, String batchNo) {
        return one("SELECT " + COLUMNS + " FROM batches WHERE product_id = ? AND batch_no = ?",
                productId.toString(), batchNo);
    }

    /** The item's batches, earliest expiry first. */
    public List<Batch> findByProduct(UUID productId) {
        return db.query(c -> {
            List<Batch> list = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT " + COLUMNS + " FROM batches WHERE product_id = ? ORDER BY expiry, rowid")) {
                s.setString(1, productId.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        list.add(read(rs));
                    }
                }
            }
            return list;
        });
    }

    public void addUnits(UUID batchId, int units) {
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE batches SET units_in_stock = units_in_stock + ?, updated_at = ? WHERE id = ?")) {
                s.setInt(1, units);
                s.setString(2, now());
                s.setString(3, batchId.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Takes units off the batch; false, and nothing changes, if it doesn't have that many. */
    public boolean removeUnits(UUID batchId, int units) {
        return db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE batches SET units_in_stock = units_in_stock - ?, "
                    + "updated_at = ? WHERE id = ? AND units_in_stock >= ?")) {
                s.setInt(1, units);
                s.setString(2, now());
                s.setString(3, batchId.toString());
                s.setInt(4, units);
                return s.executeUpdate() == 1;
            }
        });
    }

    /** Units in the item's batches that haven't expired; a batch below zero counts as none. */
    public int sellableUnits(UUID productId, LocalDate today) {
        return findByProduct(productId).stream()
                .filter(b -> !Expiry.isExpired(b.expiry(), today))
                .mapToInt(b -> Math.max(0, b.unitsInStock()))
                .sum();
    }

    private Optional<Batch> one(String sql, String first, String second) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, first);
                if (second != null) {
                    s.setString(2, second);
                }
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? Optional.of(read(rs)) : Optional.<Batch>empty();
                }
            }
        });
    }

    private String now() {
        return Timestamps.format(Timestamps.now(clock));
    }

    static Batch read(ResultSet rs) throws SQLException {
        return new Batch(UUID.fromString(rs.getString("id")), rs.getString("short_code"),
                UUID.fromString(rs.getString("product_id")), rs.getString("batch_no"),
                YearMonth.parse(rs.getString("expiry")), Money.ofPaise(rs.getLong("mrp_paise")),
                Money.ofPaise(rs.getLong("purchase_rate_paise")), rs.getInt("units_in_stock"));
    }
}
