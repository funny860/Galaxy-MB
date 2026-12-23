package com.medbilling.core.db;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * The shop's SQLite database: one connection, migrated on open. Every method is synchronized
 * because the screens and the counter sync thread share it.
 */
public final class Database implements AutoCloseable {
    private static final List<String> MIGRATIONS = List.of("db/V1__init.sql",
            "db/V2__payments_and_staff.sql", "db/V3__stock_corrections.sql", "db/V4__pack_photos.sql",
            "db/V5__correction_person.sql");

    private final Connection connection;
    private int depth;

    private Database(Connection connection) {
        this.connection = connection;
    }

    /** Opens (creating if needed) the database file and brings its schema up to date. */
    public static Database open(Path file) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try (Statement s = c.createStatement()) {
                s.execute("PRAGMA foreign_keys=ON");
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA busy_timeout=5000");
            }
            Database db = new Database(c);
            db.migrate();
            return db;
        } catch (SQLException e) {
            throw new DataAccessException("Could not open database " + file, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A fresh database that lives only in memory, for tests. */
    public static Database inMemory() {
        try {
            Connection c = DriverManager.getConnection("jdbc:sqlite::memory:");
            try (Statement s = c.createStatement()) {
                s.execute("PRAGMA foreign_keys=ON");
            }
            Database db = new Database(c);
            db.migrate();
            return db;
        } catch (SQLException e) {
            throw new DataAccessException("Could not open in-memory database", e);
        }
    }

    /**
     * Runs work in a transaction, committing if it returns and rolling back if it throws. A call
     * made inside another call's work joins the outer transaction.
     */
    public synchronized <T> T inTransaction(SqlWork<T> work) {
        if (depth > 0) {
            depth++;
            try {
                return work.run(connection);
            } catch (SQLException e) {
                throw new DataAccessException(e.getMessage(), e);
            } finally {
                depth--;
            }
        }
        depth = 1;
        try {
            connection.setAutoCommit(false);
            T result = work.run(connection);
            connection.commit();
            return result;
        } catch (SQLException e) {
            rollback(e);
            throw new DataAccessException(e.getMessage(), e);
        } catch (RuntimeException | Error e) {
            rollback(e);
            throw e;
        } finally {
            depth = 0;
            try {
                connection.setAutoCommit(true);
            } catch (SQLException e) {
                throw new DataAccessException(e.getMessage(), e);
            }
        }
    }

    /** Runs work without opening a transaction. */
    public synchronized <T> T query(SqlWork<T> work) {
        try {
            return work.run(connection);
        } catch (SQLException e) {
            throw new DataAccessException(e.getMessage(), e);
        }
    }

    /** Replaces this database's contents with the file's (another shop database, such as a backup). */
    public synchronized void restoreFrom(Path file) {
        String path = file.toAbsolutePath().toString().replace("'", "''");
        query(c -> {
            try (Statement s = c.createStatement()) {
                s.executeUpdate("restore from '" + path + "'");
            }
            return null;
        });
    }

    public synchronized int schemaVersion() {
        return query(Database::userVersion);
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new DataAccessException(e.getMessage(), e);
        }
    }

    private void rollback(Throwable cause) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            cause.addSuppressed(e);
        }
    }

    private void migrate() {
        int current = query(Database::userVersion);
        for (int i = current; i < MIGRATIONS.size(); i++) {
            String script = readResource(MIGRATIONS.get(i));
            int version = i + 1;
            inTransaction(c -> {
                try (Statement s = c.createStatement()) {
                    for (String sql : script.split(";\\s*(\\r?\\n|$)")) {
                        if (!sql.isBlank()) {
                            s.execute(sql);
                        }
                    }
                    s.execute("PRAGMA user_version = " + version);
                }
                return null;
            });
        }
    }

    private static int userVersion(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("PRAGMA user_version")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String readResource(String name) {
        try (InputStream in = Database.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Missing migration " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
