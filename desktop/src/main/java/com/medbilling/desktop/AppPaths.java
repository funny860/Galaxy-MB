package com.medbilling.desktop;

import java.nio.file.Path;

/** Where the shop's data lives on this computer. */
public final class AppPaths {
    private AppPaths() {
    }

    /** {@code medbilling.home} if set, else {@code %APPDATA%\MedBilling} on Windows, else {@code ~/.medbilling}. */
    public static Path dataDir() {
        String home = System.getProperty("medbilling.home");
        if (home != null && !home.isBlank()) {
            return Path.of(home);
        }
        String appData = System.getenv("APPDATA");
        if (System.getProperty("os.name", "").startsWith("Windows") && appData != null && !appData.isBlank()) {
            return Path.of(appData, "MedBilling");
        }
        return Path.of(System.getProperty("user.home"), ".medbilling");
    }
}
