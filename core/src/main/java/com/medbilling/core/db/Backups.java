package com.medbilling.core.db;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Daily copies of the shop's database. */
public final class Backups {
    private static final String PREFIX = "medbilling-";
    private static final String SUFFIX = ".db";

    private Backups() {
    }

    /** Copies the database to {@code dir/medbilling-YYYY-MM-DD.db}, replacing that day's copy if there is one. */
    public static Path backupNow(Database db, Path dir, LocalDate day) {
        Path target = dir.resolve(PREFIX + day + SUFFIX).toAbsolutePath();
        try {
            Files.createDirectories(dir);
            Files.deleteIfExists(target);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not prepare backup folder " + dir, e);
        }
        String path = target.toString().replace("'", "''");
        db.query(c -> {
            try (Statement s = c.createStatement()) {
                s.executeUpdate("backup to '" + path + "'");
            }
            return null;
        });
        return target;
    }

    /** Keeps the newest {@code keep} backups and deletes the rest. */
    public static void prune(Path dir, int keep) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> backups = files
                    .filter(f -> {
                        String name = f.getFileName().toString();
                        return name.startsWith(PREFIX) && name.endsWith(SUFFIX);
                    })
                    .sorted(Comparator.comparing((Path f) -> f.getFileName().toString()).reversed())
                    .toList();
            for (Path old : backups.subList(Math.min(keep, backups.size()), backups.size())) {
                Files.deleteIfExists(old);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not tidy backups in " + dir, e);
        }
    }
}
