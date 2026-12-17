package com.medbilling.desktop;

import javafx.scene.Node;

/** What the bill's lines ask the billing screen to do. */
public interface LineActions {
    void setUnits(int index, int units);

    void typeUnits(int index, String text);

    void editDiscount(int index, Node anchor);

    void remove(int index);
}
