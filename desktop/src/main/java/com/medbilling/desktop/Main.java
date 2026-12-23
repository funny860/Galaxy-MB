package com.medbilling.desktop;

import javafx.application.Application;

/** Starts the app from a plain jar, where the JavaFX launcher cannot find an Application main class. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(MedBillingApp.class, args);
    }
}
