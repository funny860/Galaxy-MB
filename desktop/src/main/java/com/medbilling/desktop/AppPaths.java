package com.medbilling.desktop;

import java.nio.file.Path;

/** Where the shop's data lives on this computer. */
public final class AppPaths {
    private AppPaths() {
    }

    /**
     * {@code medbilling.home} if set, else {@code %APPDATA%\MedBilling} on Windows,
     * {@code ~/Library/Application Support/MedBilling} on a Mac, else {@code ~/.medbilling}.
     */
    public static Path dataDir() {
        return dataDir(System.getProperty("medbilling.home"), System.getProperty("os.name", ""),
                System.getenv("APPDATA"), System.getProperty("user.home"));
    }

    static Path dataDir(String home, String osName, String appData, String userHome) {
        if (home != null && !home.isBlank()) {
            return Path.of(home);
        }
        if (osName.startsWith("Windows") && appData != null && !appData.isBlank()) {
            return Path.of(appData, "MedBilling");
        }
        if (osName.startsWith("Mac")) {
            return Path.of(userHome, "Library", "Application Support", "MedBilling");
        }
        return Path.of(userHome, ".medbilling");
    }
}
