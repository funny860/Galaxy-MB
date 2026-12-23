package com.medbilling.core.catalog;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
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

    /**
     * Saves new details for a stored item: generic name, manufacturer, HSN, GST, schedule and default discount. The
     * name, pack size and unit stay as they are, because invoices find the item by them. Returns the item as saved;
     * nothing is logged when nothing changed.
     */
    public Product edit(Product edited) {
        Product stored = findById(edited.id())
                .orElseThrow(() -> new IllegalArgumentException("This item is not in the shop any more"));
        if (!stored.name().equals(edited.name()) || stored.packSize() != edited.packSize()
                || !stored.unit().equals(edited.unit())) {
            throw new IllegalArgumentException("The name and pack size can't be changed: invoices find the item by "
                    + "them");
        }
        if (edited.gstBasisPoints() < 0 || edited.gstBasisPoints() > 4000) {
            throw new IllegalArgumentException("GST must be between 0% and 40%");
        }
        String hsn = strip(edited.hsn());
        if (!hsn.isEmpty() && !hsn.matches("\\d{4,8}")) {
            throw new IllegalArgumentException("HSN is 4 to 8 digits, or leave it empty");
        }
        if (edited.defaultDiscountBasisPoints() < 0 || edited.defaultDiscountBasisPoints() > 10_000) {
            throw new IllegalArgumentException("Discount must be between 0% and 100%");
        }
        Product clean = new Product(stored.id(), stored.name(), strip(edited.genericName()),
                strip(edited.manufacturer()), hsn, edited.gstBasisPoints(), stored.packSize(), stored.unit(),
                edited.schedule() == null ? stored.schedule() : edited.schedule(),
                edited.defaultDiscountBasisPoints());
        if (!clean.equals(stored)) {
            save(clean);
        }
        return clean;
    }

    /** Items by name with their stock, for the Items screen; an expired batch is one whose month is over. */
    public List<ItemListing> list(ItemFilter filter, LocalDate today) {
        String having = switch (filter) {
            case ALL -> "";
            case BELOW_ZERO -> " HAVING below_zero = 1";
            case EXPIRED_WITH_STOCK -> " HAVING expired_with_stock = 1";
        };
        String sql = "SELECT p.id, p.name, p.generic_name, p.manufacturer, p.hsn, p.gst_bp, p.pack_size, p.unit, "
                + "p.schedule, p.default_discount_bp, COALESCE(SUM(b.units_in_stock), 0) AS units, "
                + "COALESCE(MAX(b.units_in_stock < 0), 0) AS below_zero, "
                + "COALESCE(MAX(b.expiry < ? AND b.units_in_stock > 0), 0) AS expired_with_stock "
                + "FROM products p LEFT JOIN batches b ON b.product_id = p.id "
                + "GROUP BY p.id" + having + " ORDER BY p.name_key, p.pack_size";
        return db.query(c -> {
            List<ItemListing> list = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, YearMonth.from(today).toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        list.add(new ItemListing(read(rs), rs.getInt("units"), rs.getInt("below_zero") == 1,
                                rs.getInt("expired_with_stock") == 1));
                    }
                }
            }
            return list;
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

    private static String strip(String text) {
        return text == null ? "" : text.strip();
    }

    /** Reads a product from a row holding {@link #COLUMNS}. */
    public static Product read(ResultSet rs) throws SQLException {
        return new Product(UUID.fromString(rs.getString("id")), rs.getString("name"), rs.getString("generic_name"),
                rs.getString("manufacturer"), rs.getString("hsn"), rs.getInt("gst_bp"), rs.getInt("pack_size"),
                rs.getString("unit"), Schedule.valueOf(rs.getString("schedule")), rs.getInt("default_discount_bp"));
    }
}
