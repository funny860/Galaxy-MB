package com.medbilling.core.catalog;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stored items. */
public final class ProductRepository {
    static final String COLUMNS = "id, name, generic_name, manufacturer, hsn, gst_bp, pack_size, unit, schedule, "
            + "default_discount_bp";

    private final Database db;
    private final Clock clock;

    public ProductRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** Inserts the item, or updates it if its id is already stored, and logs it for the other counters. */
    public void save(Product p) {
        db.inTransaction(c -> {
            LocalDateTime now = Timestamps.now(clock);
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO products (id, name, name_key, generic_name, manufacturer, hsn, gst_bp, pack_size,
                      unit, schedule, default_discount_bp, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET name = excluded.name, name_key = excluded.name_key,
                      generic_name = excluded.generic_name, manufacturer = excluded.manufacturer, hsn = excluded.hsn,
                      gst_bp = excluded.gst_bp, pack_size = excluded.pack_size, unit = excluded.unit,
                      schedule = excluded.schedule, default_discount_bp = excluded.default_discount_bp,
                      updated_at = excluded.updated_at""")) {
                s.setString(1, p.id().toString());
                s.setString(2, p.name());
                s.setString(3, Names.normalize(p.name()));
                s.setString(4, p.genericName());
                s.setString(5, p.manufacturer());
                s.setString(6, p.hsn());
                s.setInt(7, p.gstBasisPoints());
                s.setInt(8, p.packSize());
                s.setString(9, p.unit());
                s.setString(10, p.schedule().name());
                s.setInt(11, p.defaultDiscountBasisPoints());
                s.setString(12, Timestamps.format(now));
                s.executeUpdate();
            }
            ChangeLog.record(c, now, "product", p.id().toString(), p);
            return null;
        });
    }

    public Optional<Product> findById(UUID id) {
        return one("SELECT " + COLUMNS + " FROM products WHERE id = ?", id.toString());
    }

    /** Finds an item by name (compared with {@link Names#normalize}) and pack size. */
    public Optional<Product> findByNameAndPack(String name, int packSize) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT " + COLUMNS + " FROM products WHERE name_key = ? AND pack_size = ?")) {
                s.setString(1, Names.normalize(name));
                s.setInt(2, packSize);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? Optional.of(read(rs)) : Optional.<Product>empty();
                }
            }
        });
    }

    public List<Product> findAll() {
        return db.query(c -> {
            List<Product> all = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT " + COLUMNS + " FROM products ORDER BY name_key");
                 ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    all.add(read(rs));
                }
            }
            return all;
        });
    }

    private Optional<Product> one(String sql, String arg) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, arg);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? Optional.of(read(rs)) : Optional.<Product>empty();
                }
            }
        });
    }

    /** Reads a product from a row holding {@link #COLUMNS}. */
    public static Product read(ResultSet rs) throws SQLException {
        return new Product(UUID.fromString(rs.getString("id")), rs.getString("name"), rs.getString("generic_name"),
                rs.getString("manufacturer"), rs.getString("hsn"), rs.getInt("gst_bp"), rs.getInt("pack_size"),
                rs.getString("unit"), Schedule.valueOf(rs.getString("schedule")), rs.getInt("default_discount_bp"));
    }
}
