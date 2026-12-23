package com.medbilling.desktop;

import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextInputControl;
import javafx.scene.text.Text;
import org.testfx.util.WaitForAsyncUtils;

/** Checks screens make: nothing cut, as BillingPaneTest does for the bill. */
final class ScreenChecks {
    private ScreenChecks() {
    }

    /**
     * Text and controls under the nodes that are cut: drawn shorter than their text ("full -> drawn"), running past
     * the edge of their table cell ("full past edge"), or typed text wider than its box ("full doesn't fit").
     */
    static List<String> cutIn(List<Node> nodes) {
        WaitForAsyncUtils.waitForFxEvents();
        List<String> cut = new ArrayList<>();
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> nodes.forEach(n -> walk(n, null, cut)));
        return cut;
    }

    private static void walk(Node node, Bounds cell, List<String> cut) {
        assert Platform.isFxApplicationThread();
        if (!node.isVisible()) {
            return;
        }
        if (node instanceof TableCell<?, ?> c && c.getTableColumn() != null) {
            cell = c.localToScene(c.getLayoutBounds());
        }
        if (node instanceof Labeled l && l.getText() != null && !l.getText().isEmpty()
                && l.lookup(".text") instanceof Text drawn && !drawn.getText().equals(l.getText())) {
            cut.add(l.getText() + " -> " + drawn.getText());
        }
        if (node instanceof TextInputControl field && !field.getText().isEmpty()) {
            Text text = new Text(field.getText());
            text.setFont(field.getFont());
            double room = field.getWidth() - field.snappedLeftInset() - field.snappedRightInset();
            if (text.getLayoutBounds().getWidth() > room + 0.5) {
                cut.add(field.getText() + " doesn't fit");
            }
        }
        if (cell != null && node instanceof Control control && !(control instanceof TableCell)) {
            Bounds own = control.localToScene(control.getLayoutBounds());
            if (own.getMinX() < cell.getMinX() - 0.5 || own.getMaxX() > cell.getMaxX() + 0.5) {
                cut.add((control instanceof Labeled l ? l.getText() : control.getStyleClass().toString())
                        + " past edge");
            }
        }
        if (node instanceof Parent parent) {
            Bounds inCell = cell;
            parent.getChildrenUnmodifiable().forEach(child -> walk(child, inCell, cut));
        }
    }
}
