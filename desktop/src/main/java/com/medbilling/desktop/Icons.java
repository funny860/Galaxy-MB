package com.medbilling.desktop;

import javafx.scene.Node;
import javafx.scene.shape.SVGPath;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

/** Line icons, coloured and sized by the stylesheet. */
public final class Icons {
    private Icons() {
    }

    public static FontIcon of(Feather icon) {
        FontIcon i = new FontIcon(icon);
        i.getStyleClass().add("icon");
        return i;
    }

    /** Six vertical bars: Feather has no barcode. */
    public static Node barcode() {
        SVGPath bars = new SVGPath();
        bars.setContent("M1 2h2v14H1z M5 2h1v14H5z M8 2h2v14H8z M12 2h1v14h-1z M15 2h1v14h-1z M17 2h1v14h-1z");
        bars.getStyleClass().add("icon");
        return bars;
    }
}
