package com.medbilling.core.customer;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.LocalDateTime;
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

    /**
     * Stores the name for the phone and logs it for the other counters. A blank name, or the name already stored,
     * changes nothing and is not logged: a bill saved without the name must not wipe it on every counter.
     */
    public void remember(String phone, String name) {
        String given = name == null ? "" : name.strip();
        if (given.isEmpty()) {
            return;
        }
        db.inTransaction(c -> {
            if (nameFor(phone).filter(given::equals).isPresent()) {
                return null;
            }
            LocalDateTime now = Timestamps.now(clock);
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO customers (phone, name, updated_at) VALUES (?, ?, ?)
                    ON CONFLICT (phone) DO UPDATE SET name = excluded.name, updated_at = excluded.updated_at""")) {
                s.setString(1, phone);
                s.setString(2, given);
                s.setString(3, Timestamps.format(now));
                s.executeUpdate();
            }
            ChangeLog.record(c, now, "customer", phone, ChangeLog.fields("phone", phone, "name", given));
            return null;
        });
    }
}
