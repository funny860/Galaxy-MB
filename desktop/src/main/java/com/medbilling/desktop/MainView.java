package com.medbilling.desktop;

import com.medbilling.core.staff.Session;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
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
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

/** The window: a rail of screens on the left, the current screen in the middle. */
public final class MainView extends BorderPane {
    private static final double FACE_GAP = 4;

    private final List<Label> keyCaps = new ArrayList<>();
    private final Node logo = logo();
    private double fullButtons;
    private double fullAtFont = -1;
    private final VBox rail = new VBox() {
        @Override
        protected void layoutChildren() {
            fitRail();
            super.layoutChildren();
        }
    };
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
    private BooleanSupplier billInProgress = () -> false;
    /** While a lock waits for the bill being made, looks again every 2 seconds whether it is done. */
    private final Timeline lockWhenFree = new Timeline(new KeyFrame(Duration.seconds(2), e -> refreshAccess()));

    public MainView() {
        rail.setId("rail");
        rail.getStyleClass().add("rail");
        buttons.setSpacing(6);
        buttons.setAlignment(Pos.TOP_CENTER);
        statusLabel.setId("statusLabel");
        statusLabel.getStyleClass().add("muted");
        statusLabel.setWrapText(true);
        statusLabel.setMinHeight(Region.USE_PREF_SIZE);              // the status is never cut: the rest makes room
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        rail.getChildren().addAll(logo, buttons, spacer, statusLabel);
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
        lockWhenFree.setCycleCount(Animation.INDEFINITE);
        sceneProperty().addListener((obs, old, now) -> {
            if (old != null) {
                old.removeEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            }
            if (now != null) {
                now.addEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            } else {
                lockWhenFree.stop();                              // a window replaced after joining
            }
        });
    }

    /** Adds a screen to the rail; the first one added is shown. */
    public void addScreen(String id, String label, Feather icon, KeyCode key, Node content) {
        Label name = new Label(label);
        name.getStyleClass().add("rail-label");
        Label keyCap = new Label(key.getName());
        keyCap.getStyleClass().add("key");
        keyCaps.add(keyCap);
        VBox face = new VBox(FACE_GAP, Icons.of(icon), name, keyCap);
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

    /** Shows the screen, unless it is an owner's and no owner is signed in: then the screen on show stays. */
    public void show(String id) {
        Node content = screens.get(id);
        if (content == null) {
            throw new IllegalArgumentException("No screen " + id);
        }
        if (!allowed(id)) {
            ToggleButton shown = navButtons.get(current);
            if (shown != null && !shown.isSelected()) {
                shown.setSelected(true);
            }
            return;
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
     * While this says a bill is being made here, a lock that comes from another counter waits for it: when logins
     * are turned on there, or the person signed in here is taken off the staff list, the counter asks who is there
     * once no bill is being made. Lock, and starting the app, ask at once.
     */
    public void holdLockWhile(BooleanSupplier billInProgress) {
        this.billInProgress = billInProgress;
    }

    /**
     * Logins: a Lock button on the rail once the shop has an owner, the lock screen whenever nobody is signed in,
     * and owner-only screens hidden from staff. Staff changes made on other counters count too, once they arrive.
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
        lockButton.setMaxHeight(Region.USE_PREF_SIZE);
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
        if (s.loginsOn() && s.current().isEmpty()) {
            showLockScreen();                             // at start the counter asks who is there, open bills or not
        }
    }

    /**
     * In large text, with Lock on the rail and a long status, the rail can run out of height. It then turns compact:
     * the logo and the key captions under the screens go and the buttons get shorter, so the status is never cut;
     * the keys still work. Whether the full rail fits is judged from its full button height, measured while it was last full at
     * this text size, so it doesn't flip back and forth.
     */
    private void fitRail() {
        boolean compact = rail.getStyleClass().contains("compact");
        double font = statusLabel.getFont().getSize();
        if (compact && font != fullAtFont) {
            setCompact(false);                                     // the text size changed: measure the full rail again
            return;
        }
        if (!compact) {
            fullButtons = fitted(buttons, -1);
            fullAtFont = font;
        }
        double width = rail.getWidth() - rail.snappedLeftInset() - rail.snappedRightInset();
        double needed = rail.snappedTopInset() + rail.snappedBottomInset() + fullButtons;
        int shown = 1;
        for (Node n : rail.getChildren()) {
            if (n != buttons && (n.isManaged() || n == logo)) {
                needed += fitted(n, width);
                shown++;
            }
        }
        needed += rail.getSpacing() * (shown - 1);
        boolean fits = needed <= rail.getHeight() + 0.5;
        if (fits == compact) {
            setCompact(!fits);
        }
    }

    private List<Node> keyCapsAndLogo() {
        List<Node> all = new ArrayList<>(keyCaps);
        all.add(logo);
        return all;
    }

    private static double fitted(Node n, double width) {
        return Math.max(n.minHeight(width), Math.min(n.prefHeight(width), n.maxHeight(width)));
    }

    private void setCompact(boolean compact) {
        if (compact) {
            rail.getStyleClass().add("compact");
        } else {
            rail.getStyleClass().remove("compact");
        }
        for (Node n : keyCapsAndLogo()) {
            n.setManaged(!compact);
            n.setVisible(!compact);
        }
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
        lockWhenFree.stop();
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
        boolean nobody = session.current().isEmpty();
        if (lockScreen != null) {
            if (!on) {
                unlocked();                               // logins were turned off on another counter
            } else if (nobody) {
                lockScreen.refresh();                     // names may have come or gone by sync
            }
        } else if (on && nobody && !billInProgress.getAsBoolean()) {
            showLockScreen();
        } else if (current != null && !allowed(current)) {
            show(screens.keySet().iterator().next());
        }
        if (on && nobody && lockScreen == null && getScene() != null) {
            lockWhenFree.play();                          // the lock waits for the bill being made
        } else {
            lockWhenFree.stop();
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
