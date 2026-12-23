package com.medbilling.desktop;

import java.util.ArrayList;
import java.util.List;
import javafx.beans.binding.DoubleExpression;
import javafx.css.CssMetaData;
import javafx.css.SimpleStyleableDoubleProperty;
import javafx.css.Styleable;
import javafx.css.StyleConverter;
import javafx.css.StyleableDoubleProperty;
import javafx.css.StyleableProperty;
import javafx.scene.layout.Region;

/**
 * A length set in app.css with {@code -mb-length}, for a size Java has to know, such as a table column's width. Put
 * it among the screen's nodes (it is never drawn) so it follows the screen's font size.
 */
final class CssLength extends Region {
    private static final CssMetaData<CssLength, Number> LENGTH = new CssMetaData<>("-mb-length",
            StyleConverter.getSizeConverter(), 0.0) {
        @Override
        public boolean isSettable(CssLength node) {
            return !node.length.isBound();
        }

        @Override
        public StyleableProperty<Number> getStyleableProperty(CssLength node) {
            return node.length;
        }
    };
    private static final List<CssMetaData<? extends Styleable, ?>> CSS;

    static {
        List<CssMetaData<? extends Styleable, ?>> all = new ArrayList<>(Region.getClassCssMetaData());
        all.add(LENGTH);
        CSS = List.copyOf(all);
    }

    private final StyleableDoubleProperty length = new SimpleStyleableDoubleProperty(LENGTH, this, "length", 0.0);

    CssLength(String styleClass) {
        getStyleClass().add(styleClass);
        setManaged(false);          // no size and no background: never drawn, but styled like its neighbours
        setMouseTransparent(true);
    }

    DoubleExpression length() {
        return length;
    }

    @Override
    public List<CssMetaData<? extends Styleable, ?>> getCssMetaData() {
        return CSS;
    }
}
