package com.medbilling.core.customer;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.Optional;

/** One name per phone number; the latest name typed wins. */
public final class CustomerRepository {
    private final Database db;
    private final Clock clock;

    public CustomerRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public Optional<String> nameFor(String phone) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT name FROM customers WHERE phone = ?")) {
                s.setString(1, phone);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getString(1)) : Optional.<String>empty();
                }
            }
        });
    }

    public void remember(String phone, String name) {
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO customers (phone, name, updated_at) VALUES (?, ?, ?)
                    ON CONFLICT (phone) DO UPDATE SET name = excluded.name, updated_at = excluded.updated_at""")) {
                s.setString(1, phone);
                s.setString(2, name);
                s.setString(3, Timestamps.format(Timestamps.now(clock)));
                s.executeUpdate();
            }
            return null;
        });
    }
}
