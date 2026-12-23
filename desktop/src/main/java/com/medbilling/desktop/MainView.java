package com.medbilling.desktop;

import com.medbilling.core.staff.Session;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import javafx.application.Platform;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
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
    private final Button lockButton = new Button("Lock");
    private final Label lockName = new Label();
    private final Set<String> ownerOnly = new HashSet<>();
    private Session session;
    private LockScreen lockScreen;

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
        if (lockScreen == null) {
            setCenter(content);
        }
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

    /** Only an owner sees this screen once logins are on. */
    public void setOwnerOnly(String id) {
        ownerOnly.add(id);
        refreshAccess();
    }

    /**
     * Logins: a Lock button on the rail once the shop has an owner, the lock screen whenever nobody is signed in,
     * and owner-only screens hidden from staff.
     */
    public void useSession(Session s) {
        session = s;
        lockButton.setId("lockButton");
        lockButton.getStyleClass().addAll("rail-button", "lock-button");
        Label text = new Label("Lock");
        text.getStyleClass().add("rail-label");
        lockName.getStyleClass().add("lock-name");
        lockName.setMaxWidth(Double.MAX_VALUE);                  // a long name wraps under Lock
        VBox face = new VBox(2, Icons.of(Feather.LOCK), text, lockName);
        face.setAlignment(Pos.CENTER);
        lockButton.setGraphic(face);
        lockButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        lockButton.setMaxWidth(Double.MAX_VALUE);
        lockButton.setOnAction(e -> lock());
        rail.getChildren().add(rail.getChildren().indexOf(statusLabel), lockButton);
        s.onChange(() -> {
            if (Platform.isFxApplicationThread()) {
                refreshAccess();
            } else {
                Platform.runLater(this::refreshAccess);
            }
        });
        refreshAccess();
    }

    /** Signs whoever is at the counter out and asks who is next. */
    public void lock() {
        if (session != null) {
            session.lock();
            showLockScreen();
        }
    }

    private void showLockScreen() {
        if (lockScreen != null) {
            return;
        }
        lockScreen = new LockScreen(session, this::unlocked);
        setLeft(null);
        setCenter(lockScreen);
    }

    private void unlocked() {
        lockScreen = null;
        setLeft(rail);
        refreshAccess();
        show(allowed(current) ? current : screens.keySet().iterator().next());
    }

    private boolean allowed(String id) {
        return session == null || !ownerOnly.contains(id) || session.canManage();
    }

    private void refreshAccess() {
        if (session == null) {
            return;
        }
        boolean on = session.loginsOn();
        lockButton.setVisible(on);
        lockButton.setManaged(on);
        String name = session.currentName();
        lockName.setText(name);
        lockButton.setAccessibleText(name.isEmpty() ? "Lock" : "Lock. " + name + " is signed in.");
        for (String id : ownerOnly) {
            ToggleButton b = navButtons.get(id);
            if (b != null) {
                b.setVisible(allowed(id));
                b.setManaged(allowed(id));
            }
        }
        if (on && session.current().isEmpty()) {
            showLockScreen();
        } else if (lockScreen == null && current != null && !allowed(current)) {
            show(screens.keySet().iterator().next());
        }
    }

    private void onKey(KeyEvent e) {
        String id = keys.get(e.getCode());
        if (id != null && (lockScreen != null || !allowed(id))) {
            return;
        }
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
