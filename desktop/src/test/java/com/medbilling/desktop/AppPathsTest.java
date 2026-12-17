package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class AppPathsTest {
    private final String before = System.getProperty("medbilling.home");

    @AfterEach
    void restore() {
        if (before == null) {
            System.clearProperty("medbilling.home");
        } else {
            System.setProperty("medbilling.home", before);
        }
    }

    @Test
    void homePropertyWins() {
        System.setProperty("medbilling.home", "/tmp/shop-data");
        assertThat(AppPaths.dataDir()).isEqualTo(Path.of("/tmp/shop-data"));
    }

    @Test
    void defaultsUnderTheUsersHome() {
        System.clearProperty("medbilling.home");
        assertThat(AppPaths.dataDir().toString()).containsIgnoringCase("medbilling");
    }
}
