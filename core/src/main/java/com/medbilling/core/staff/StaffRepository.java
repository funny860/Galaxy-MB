package com.medbilling.core.staff;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The shop's staff and their PIN hashes. Every change is logged as kind {@code staff}, so every counter knows the
 * same people; someone removed stays as a removed row, so the removal reaches the other counters too.
 */
public final class StaffRepository {
    private final Database db;
    private final Clock clock;

    public StaffRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** Everyone on the staff list, by name. */
    public List<Staff> all() {
        return db.query(c -> {
            List<Staff> found = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT * FROM staff WHERE removed = 0 ORDER BY name COLLATE NOCASE, id");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    found.add(read(rs));
                }
            }
            return found;
        });
    }

    public Optional<Staff> find(UUID id) {
        return all().stream().filter(s -> s.id().equals(id)).findFirst();
    }

    /** Whether logins are on: they are once the shop has an owner. */
    public boolean ownerExists() {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT COUNT(*) FROM staff WHERE removed = 0 AND role = 'OWNER'");
                    ResultSet rs = s.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        });
    }

    public Staff add(String name, String pin, StaffRole role) {
        String clean = name == null ? "" : name.strip();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Type a name");
        }
        String hash = Pins.hash(pin);
        return db.inTransaction(c -> {
            for (Staff s : all()) {
                if (s.name().equalsIgnoreCase(clean)) {
                    throw new IllegalArgumentException(s.name() + " is already on the staff list");
                }
            }
            Staff added = new Staff(UUID.randomUUID(), clean, role, hash);
            write(c, added, false);
            return added;
        });
    }

    public void changePin(UUID id, String pin) {
        String hash = Pins.hash(pin);
        db.inTransaction(c -> {
            Staff s = existing(id);
            write(c, new Staff(s.id(), s.name(), s.role(), hash), false);
            return null;
        });
    }

    public void setRole(UUID id, StaffRole role) {
        db.inTransaction(c -> {
            Staff s = existing(id);
            if (role != StaffRole.OWNER) {
                requireAnotherOwner(s);
            }
            write(c, new Staff(s.id(), s.name(), role, s.pinHash()), false);
            return null;
        });
    }

    /** Takes someone off the staff list; the last owner stays. Their bills keep their name. */
    public void remove(UUID id) {
        db.inTransaction(c -> {
            Staff s = existing(id);
            requireAnotherOwner(s);
            write(c, s, true);
            return null;
        });
    }

    /** Takes everyone off the list, which turns logins off, for a shop locked out of its counters. */
    public int removeAll() {
        return db.inTransaction(c -> {
            List<Staff> everyone = all();
            for (Staff s : everyone) {
                write(c, s, true);
            }
            return everyone.size();
        });
    }

    public boolean pinMatches(UUID id, String pin) {
        return find(id).map(s -> Pins.matches(pin, s.pinHash())).orElse(false);
    }

    private Staff existing(UUID id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("That person is no longer on the staff list"));
    }

    private void requireAnotherOwner(Staff s) {
        if (s.isOwner() && all().stream().filter(Staff::isOwner).count() == 1) {
            throw new IllegalStateException(s.name() + " is the only owner. Add another owner first.");
        }
    }

    private void write(Connection c, Staff s, boolean removed) throws SQLException {
        LocalDateTime now = Timestamps.now(clock);
        upsert(c, s, removed, Timestamps.format(now));
        ChangeLog.record(c, now, "staff", s.id().toString(), ChangeLog.fields("id", s.id().toString(),
                "name", s.name(), "role", s.role().name(), "pinHash", s.pinHash(), "removed",
                Boolean.toString(removed)));
    }

    /** Writes the row, nothing else: no log. Call inside a transaction. */
    public static void upsert(Connection c, Staff s, boolean removed, String at) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("""
                INSERT INTO staff (id, name, role, pin_hash, removed, updated_at) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET name = excluded.name, role = excluded.role,
                  pin_hash = excluded.pin_hash, removed = excluded.removed, updated_at = excluded.updated_at""")) {
            p.setString(1, s.id().toString());
            p.setString(2, s.name());
            p.setString(3, s.role().name());
            p.setString(4, s.pinHash());
            p.setInt(5, removed ? 1 : 0);
            p.setString(6, at);
            p.executeUpdate();
        }
    }

    private static Staff read(ResultSet rs) throws SQLException {
        return new Staff(UUID.fromString(rs.getString("id")), rs.getString("name"),
                StaffRole.valueOf(rs.getString("role")), rs.getString("pin_hash"));
    }
}
