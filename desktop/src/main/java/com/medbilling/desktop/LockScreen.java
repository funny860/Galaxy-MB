package com.medbilling.desktop;

import com.medbilling.core.staff.Session;
import com.medbilling.core.staff.Staff;
import java.util.List;
import java.util.UUID;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/** Who is at the counter: tap your name, then type your 4-digit PIN on the keypad or the keyboard. */
final class LockScreen extends StackPane {
    private final Session session;
    private final Runnable onSignedIn;
    private final ToggleGroup people = new ToggleGroup();
    private final Label pinFor = new Label("Tap your name first");
    private final PasswordField pinField = new PasswordField();
    private final Label message = new Label();
    private final FlowPane names = new FlowPane(10, 10);
    private final VBox pinBox;
    private List<String> shown = List.of();
    private boolean rebuilding;

    LockScreen(Session session, Runnable onSignedIn) {
        this.session = session;
        this.onSignedIn = onSignedIn;
        setId("lockScreen");
        getStyleClass().add("lock-screen");

        Label title = new Label("Who is at the counter?");
        title.getStyleClass().add("title");
        title.setWrapText(true);
        Label hint = new Label("Tap your name, then type your PIN.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        names.getStyleClass().add("lock-people");
        showNames(session.staff().all());
        ScrollPane namesScroll = new ScrollPane(names);
        namesScroll.setFitToWidth(true);
        namesScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        namesScroll.getStyleClass().add("lock-people-scroll");
        VBox.setVgrow(namesScroll, Priority.ALWAYS);
        VBox who = new VBox(12, title, hint, namesScroll);
        who.getStyleClass().add("lock-who");
        HBox.setHgrow(who, Priority.ALWAYS);

        pinFor.setId("pinFor");
        pinFor.getStyleClass().add("semibold");
        pinFor.setWrapText(true);
        pinField.setId("pinField");
        pinField.getStyleClass().add("pin-field");
        pinField.setAccessibleText("PIN, 4 digits");
        pinField.textProperty().addListener((o, was, now) -> typed(was, now));
        message.setId("lockMessage");
        message.getStyleClass().add("message");
        message.setWrapText(true);
        message.setVisible(false);
        message.setManaged(false);
        pinBox = new VBox(12, pinFor, pinField, message, keypad());
        pinBox.getStyleClass().add("lock-pin");
        pinBox.setAlignment(Pos.TOP_CENTER);
        pinBox.setDisable(true);

        HBox card = new HBox(32, who, pinBox);
        card.getStyleClass().addAll("sheet", "lock-card");
        card.setMaxWidth(Region.USE_PREF_SIZE);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        getChildren().add(card);

        people.selectedToggleProperty().addListener((o, old, now) -> {
            if (rebuilding) {
                return;
            }
            if (now == null) {
                if (old != null) {
                    old.setSelected(true);                     // a name stays picked
                }
                return;
            }
            Staff s = (Staff) now.getUserData();
            pinFor.setText("PIN for " + s.name());
            pinBox.setDisable(false);
            pinField.clear();
            message.setVisible(false);
            message.setManaged(false);
            pinField.requestFocus();
        });
        pickTheOnlyName();
        Platform.runLater(() -> (pinBox.isDisabled() ? names : pinField).requestFocus());
    }

    /**
     * The staff list changed, perhaps on another counter: shows the names as they are now. Whoever was picked stays
     * picked, with what they typed, unless they were taken off the list.
     */
    void refresh() {
        List<Staff> staff = session.staff().all();
        if (keys(staff).equals(shown)) {
            return;
        }
        Toggle was = people.getSelectedToggle();
        UUID picked = was != null && was.getUserData() instanceof Staff s ? s.id() : null;
        rebuilding = true;
        try {
            showNames(staff);
            for (Toggle t : people.getToggles()) {
                if (t.getUserData() instanceof Staff s && s.id().equals(picked)) {
                    people.selectToggle(t);
                    pinFor.setText("PIN for " + s.name());
                }
            }
        } finally {
            rebuilding = false;
        }
        if (people.getSelectedToggle() == null) {
            pinFor.setText("Tap your name first");
            pinField.clear();
            pinBox.setDisable(true);
            message.setVisible(false);
            message.setManaged(false);
            pickTheOnlyName();
        }
    }

    private void showNames(List<Staff> staff) {
        people.getToggles().clear();
        names.getChildren().clear();
        for (Staff s : staff) {
            ToggleButton b = new ToggleButton(s.name());
            b.getStyleClass().add("lock-person");
            b.setUserData(s);
            b.setToggleGroup(people);
            b.setAccessibleText("Sign in as " + s.name());
            b.setMinWidth(Region.USE_PREF_SIZE);
            names.getChildren().add(b);
        }
        shown = keys(staff);
    }

    private static List<String> keys(List<Staff> staff) {
        return staff.stream().map(s -> s.id() + " " + s.name()).toList();
    }

    private void pickTheOnlyName() {
        if (people.getToggles().size() == 1) {
            people.selectToggle(people.getToggles().get(0));
        }
    }

    private GridPane keypad() {
        GridPane keys = new GridPane();
        keys.getStyleClass().add("pin-keypad");
        keys.setHgap(8);
        keys.setVgap(8);
        keys.setAlignment(Pos.CENTER);
        for (int n = 1; n <= 9; n++) {
            keys.add(digit(Integer.toString(n)), (n - 1) % 3, (n - 1) / 3);
        }
        Button back = new Button();
        back.setId("pinKeyBack");
        back.getStyleClass().add("pin-key");
        back.setGraphic(Icons.of(Feather.DELETE));
        back.setAccessibleText("Delete the last digit");
        back.setOnAction(e -> {
            String t = pinField.getText();
            pinField.setText(t.isEmpty() ? t : t.substring(0, t.length() - 1));
        });
        Button signIn = new Button();
        signIn.setId("signInButton");
        signIn.getStyleClass().addAll("pin-key", "primary");
        signIn.setGraphic(Icons.of(Feather.LOG_IN));
        signIn.setAccessibleText("Sign in");
        signIn.setOnAction(e -> trySignIn());
        keys.add(back, 0, 3);
        keys.add(digit("0"), 1, 3);
        keys.add(signIn, 2, 3);
        return keys;
    }

    private Button digit(String d) {
        Button b = new Button(d);
        b.setId("pinKey" + d);
        b.getStyleClass().add("pin-key");
        b.setFocusTraversable(false);
        b.setOnAction(e -> pinField.setText(pinField.getText() + d));
        return b;
    }

    /** Keeps the PIN to 4 digits and tries it as soon as the fourth one is typed. */
    private void typed(String was, String now) {
        String digits = now.replaceAll("\\D", "");
        if (digits.length() > 4) {
            digits = digits.substring(0, 4);
        }
        if (!digits.equals(now)) {
            pinField.setText(digits);
            return;
        }
        if (digits.length() == 4) {
            Platform.runLater(this::trySignIn);
        }
    }

    private void trySignIn() {
        Object picked = people.getSelectedToggle() == null ? null : people.getSelectedToggle().getUserData();
        String pin = pinField.getText();
        if (!(picked instanceof Staff s) || pin.length() != 4) {
            return;
        }
        if (session.signIn(s.id(), pin)) {
            onSignedIn.run();
            return;
        }
        pinField.clear();
        message.setText("Wrong PIN. Try again.");
        message.getStyleClass().removeAll("ok", "error");
        message.getStyleClass().add("error");
        message.setVisible(true);
        message.setManaged(true);
        pinField.requestFocus();
    }
}
