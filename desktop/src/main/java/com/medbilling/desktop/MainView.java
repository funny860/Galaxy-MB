package com.medbilling.desktop;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import org.kordamp.ikonli.feather.Feather;

/** The window: a rail of screens on the left, the current screen in the middle. */
public final class MainView extends BorderPane {
    private final VBox rail = new VBox();
    private final VBox buttons = new VBox();
    private final Label statusLabel = new Label();
    private final ToggleGroup group = new ToggleGroup();
    private final Map<String, Node> screens = new LinkedHashMap<>();
    private final Map<String, ToggleButton> navButtons = new HashMap<>();
    private final Map<KeyCode, String> keys = new HashMap<>();
    private final EventHandler<KeyEvent> keyFilter = this::onKey;
    private String current;

    public MainView() {
        rail.setId("rail");
        rail.getStyleClass().add("rail");
        buttons.setSpacing(6);
        buttons.setAlignment(Pos.TOP_CENTER);
        statusLabel.setId("statusLabel");
        statusLabel.getStyleClass().add("muted");
        statusLabel.setWrapText(true);
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        rail.getChildren().addAll(logo(), buttons, spacer, statusLabel);
        setLeft(rail);

        group.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) {
                if (old != null) {
                    old.setSelected(true);
                }
            } else {
                show((String) now.getUserData());
            }
        });
        sceneProperty().addListener((obs, old, now) -> {
            if (old != null) {
                old.removeEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            }
            if (now != null) {
                now.addEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            }
        });
    }

    /** Adds a screen to the rail; the first one added is shown. */
    public void addScreen(String id, String label, Feather icon, KeyCode key, Node content) {
        Label name = new Label(label);
        name.getStyleClass().add("rail-label");
        Label keyCap = new Label(key.getName());
        keyCap.getStyleClass().add("key");
        VBox face = new VBox(4, Icons.of(icon), name, keyCap);
        face.setAlignment(Pos.CENTER);

        ToggleButton button = new ToggleButton(label);
        button.setId(id + "Nav");
        button.getStyleClass().add("rail-button");
        button.setGraphic(face);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAccessibleText(label + ", " + key.getName());
        button.setUserData(id);
        button.setToggleGroup(group);
        button.setMaxWidth(Double.MAX_VALUE);

        screens.put(id, content);
        navButtons.put(id, button);
        keys.put(key, id);
        buttons.getChildren().add(button);
        if (current == null) {
            show(id);
        }
    }

    public void show(String id) {
        Node content = screens.get(id);
        if (content == null) {
            throw new IllegalArgumentException("No screen " + id);
        }
        current = id;
        setCenter(content);
        ToggleButton button = navButtons.get(id);
        if (!button.isSelected()) {
            button.setSelected(true);
        }
    }

    public String currentScreen() {
        return current;
    }

    public void setStatus(String text) {
        statusLabel.setText(text);
    }

    private void onKey(KeyEvent e) {
        String id = keys.get(e.getCode());
        if (id != null && !e.isShortcutDown() && !e.isAltDown()) {
            show(id);
            e.consume();
        }
    }

    private static Node logo() {
        SVGPath cross = new SVGPath();
        cross.setContent("M7 0h6v7h7v6h-7v7H7v-7H0V7h7z");
        cross.getStyleClass().add("logo-cross");
        StackPane logo = new StackPane(cross);
        logo.getStyleClass().add("logo");
        VBox.setMargin(logo, new Insets(0, 0, 12, 0));
        return logo;
    }
}
