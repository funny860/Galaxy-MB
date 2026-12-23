package com.medbilling.desktop;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/**
 * Keeps a second copy of the app from opening the same data: two copies on one PC would hand out the same bill
 * numbers. The lock goes when the app closes, and with the process if it is killed.
 */
final class AppLock implements AutoCloseable {
    static final String ALREADY_OPEN = "MedBilling is already open on this PC.";

    private final FileChannel channel;
    private final FileLock lock;

    private AppLock(FileChannel channel, FileLock lock) {
        this.channel = channel;
        this.lock = lock;
    }

    /** The lock on the data folder, or empty when another copy of the app holds it. */
    static Optional<AppLock> acquire(Path dataDir) throws IOException {
        FileChannel channel = FileChannel.open(dataDir.resolve("medbilling.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock();
            if (lock != null) {
                return Optional.of(new AppLock(channel, lock));
            }
        } catch (OverlappingFileLockException e) {
            // held by this same program
        }
        channel.close();
        return Optional.empty();
    }

    @Override
    public void close() throws IOException {
        try {
            lock.release();
        } finally {
            channel.close();
        }
    }
}
