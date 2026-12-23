package com.medbilling.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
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

    /**
     * Styles the content of a popup or dialog like the window it opens from: a popup has its own scene, which
     * does not see the window's stylesheet or its large-text setting.
     */
    public static void styleLike(Parent content, Node owner) {
        if (!content.getStylesheets().contains(STYLESHEET)) {
            content.getStylesheets().add(STYLESHEET);
        }
        if (!content.getStyleClass().contains("root")) {
            content.getStyleClass().add("root");
        }
        boolean large = owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("large-text");
        content.getStyleClass().remove("large-text");
        if (large) {
            content.getStyleClass().add("large-text");
        }
    }

    /** Styles a dialog like the window it opens from. */
    public static void styleLike(DialogPane pane, Node owner) {
        styleLike((Parent) pane, owner);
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
