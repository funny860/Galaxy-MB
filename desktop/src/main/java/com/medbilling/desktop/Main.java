package com.medbilling.desktop;

import com.medbilling.core.sync.ShopHub;
import java.util.List;
import javafx.application.Application;

/**
 * Starts the app from a plain jar, where the JavaFX launcher cannot find an Application main class. With
 * {@code --hub} it starts the shop hub instead, which needs no screen and never touches JavaFX.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        if (List.of(args).contains("--hub")) {
            ShopHub.main(args);
            return;
        }
        Application.launch(MedBillingApp.class, args);
    }
}
