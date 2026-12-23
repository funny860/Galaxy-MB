package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppLockTest {
    @TempDir
    Path dir;

    @Test
    void onlyOneCopyHoldsTheDataFolder() throws IOException {
        Optional<AppLock> first = AppLock.acquire(dir);
        assertThat(first).isPresent();
        assertThat(AppLock.acquire(dir)).isEmpty();
        first.get().close();
        try (AppLock again = AppLock.acquire(dir).orElseThrow()) {
            assertThat(again).isNotNull();
        }
    }

    @Test
    void aSecondProgramOnThePcIsKeptOut() throws Exception {
        try (AppLock held = AppLock.acquire(dir).orElseThrow()) {
            assertThat(held).isNotNull();
            assertThat(probe()).isEqualTo("already open");
        }
        assertThat(probe()).isEqualTo("free");
    }

    /** Runs {@link AppLockProbe} in a separate Java process against the same folder. */
    private String probe() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process p = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                AppLockProbe.class.getName(), dir.toString()).redirectErrorStream(true).start();
        assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        return out.lines().reduce((a, b) -> b).orElse("");
    }
}
