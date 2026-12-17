package com.medbilling.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import javafx.scene.Scene;
import javafx.scene.text.Font;

/** The bundled fonts and the stylesheet. */
public final class Theme {
    private static final List<String> FONTS = List.of("AtkinsonHyperlegibleNext-Regular",
            "AtkinsonHyperlegibleNext-SemiBold", "AtkinsonHyperlegibleNext-Bold", "AtkinsonHyperlegibleMono-Regular",
            "AtkinsonHyperlegibleMono-SemiBold");
    private static final String STYLESHEET = Theme.class.getResource("app.css").toExternalForm();
    private static boolean fontsLoaded;

    private Theme() {
    }

    /** Loads the five bundled fonts; later calls do nothing. */
    public static synchronized void loadFonts() {
        if (fontsLoaded) {
            return;
        }
        for (String name : FONTS) {
            try (InputStream in = Theme.class.getResourceAsStream("/fonts/" + name + ".ttf")) {
                if (in == null || Font.loadFont(in, 16) == null) {
                    throw new IllegalStateException("Font " + name + " could not be loaded");
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        fontsLoaded = true;
    }

    /** Adds the stylesheet once and turns large text on or off. */
    public static void apply(Scene scene, boolean largeText) {
        if (!scene.getStylesheets().contains(STYLESHEET)) {
            scene.getStylesheets().add(STYLESHEET);
        }
        var classes = scene.getRoot().getStyleClass();
        if (largeText && !classes.contains("large-text")) {
            classes.add("large-text");
        } else if (!largeText) {
            classes.removeAll("large-text");
        }
    }
}
