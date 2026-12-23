package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.sync.SyncStatus;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class LockScreenTest extends ApplicationTest {
    private Services services;
    private Stage stage;
    private MainView view;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        Theme.loadFonts();
        stage.setScene(new Scene(new javafx.scene.layout.Pane(), 1366, 768));
        Theme.apply(stage.getScene(), false);
        stage.show();
    }

    /** Builds the window as the app does at start, over the shop as it is now. */
    private void open() {
        interact(() -> {
            view = MedBillingApp.buildMainView(services, new FakeCounterControl(),
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), 9));
            stage.getScene().setRoot(view);
            Theme.apply(stage.getScene(), stage.getScene().getRoot().getStyleClass().contains("large-text"));
        });
    }

    private boolean showing(String selector) {
        return lookup(selector).tryQuery().map(Node::isVisible).orElse(false);
    }

    @Test
    void lockScreenAppearsOnlyOnceAnOwnerExists() {
        open();
        assertThat(showing("#lockScreen")).isFalse();
        assertThat(showing("#lockButton")).isFalse();
        interact(() -> services.session().add("Asha", "2580", StaffRole.OWNER));
        assertThat(showing("#lockButton")).isTrue();
        assertThat(lookup("#lockButton").queryLabeled().getAccessibleText()).isEqualTo("Lock. Asha is signed in.");
        clickOn("#lockButton");
        assertThat(showing("#lockScreen")).isTrue();
        assertThat(showing("#rail")).isFalse();
        assertThat(services.session().current()).isEmpty();
    }

    @Test
    void signingInTakesTheRightPinFromTheKeypad() {
        Staff asha = services.session().add("Asha", "2580", StaffRole.OWNER);
        services.session().lock();
        open();
        assertThat(showing("#lockScreen")).isTrue();
        clickOn("Asha");
        for (String d : new String[] {"1", "1", "1", "1"}) {
            clickOn("#pinKey" + d);
        }
        assertThat(lookup("#lockMessage").queryLabeled().getText()).isEqualTo("Wrong PIN. Try again.");
        assertThat(lookup("#pinField").queryTextInputControl().getText()).isEmpty();
        assertThat(showing("#lockScreen")).isTrue();
        for (String d : new String[] {"2", "5", "8", "0"}) {
            clickOn("#pinKey" + d);
        }
        assertThat(showing("#lockScreen")).isFalse();
        assertThat(showing("#rail")).isTrue();
        assertThat(services.session().current()).contains(asha);
    }

    @Test
    void staffCannotOpenSettings() {
        services.session().add("Asha", "2580", StaffRole.OWNER);
        Staff ravi = services.session().add("Ravi", "1111", StaffRole.STAFF);
        services.session().lock();
        open();
        clickOn("Ravi");
        write("1111");
        assertThat(services.session().current()).contains(ravi);
        assertThat(showing("#settingsNav")).isFalse();
        type(KeyCode.F9);
        assertThat(view.currentScreen()).isEqualTo("billing");
        assertThat(showing("#billsNav")).isTrue();
        clickOn("#lockButton");
        clickOn("Asha");
        write("2580");
        assertThat(showing("#settingsNav")).isTrue();
        type(KeyCode.F9);
        assertThat(view.currentScreen()).isEqualTo("settings");
    }

    @Test
    void staffCannotEditItemsOrCorrectStock() {   // the Items screen is where both happen
        services.session().add("Asha", "2580", StaffRole.OWNER);
        services.session().add("Ravi", "1111", StaffRole.STAFF);
        services.session().lock();
        open();
        clickOn("Ravi");
        write("1111");
        assertThat(showing("#itemsNav")).isFalse();
        type(KeyCode.F7);
        assertThat(view.currentScreen()).isEqualTo("billing");
        clickOn("#lockButton");
        clickOn("Asha");
        write("2580");
        assertThat(showing("#itemsNav")).isTrue();
        type(KeyCode.F7);
        assertThat(view.currentScreen()).isEqualTo("items");
    }

    @Test
    void theRailShowsTheWholeStatusWithLargeTextAndLogins() {
        services.session().add("Asha Lakshmi Narayanan", "2580", StaffRole.OWNER);   // signed in on adding
        open();
        interact(() -> {
            stage.setHeight(stage.getHeight() - 70);       // a maximised window under Windows' title bar and taskbar
            Theme.apply(stage.getScene(), true);
            view.setStatus(StatusText.of(CounterRole.JOINED, 2, 0,         // the longest status a counter shows
                    new SyncStatus(false, LocalDateTime.of(2026, 12, 16, 21, 12), 3, StatusText.NOT_REACHABLE),
                    null, TestData.TODAY));
        });
        assertThat(showing("#lockButton")).isTrue();
        assertThat(cutIn("#rail")).isEmpty();
        Node status = lookup("#statusLabel").query();                      // and not pushed off the bottom
        assertThat(status.localToScene(status.getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(stage.getScene().getHeight());
        assertThat(lookup("#billingNav").queryAs(javafx.scene.layout.Region.class).getHeight())
                .isGreaterThanOrEqualTo(2.75 * 20);                       // still a comfortable touch target
        interact(() -> {
            Theme.apply(stage.getScene(), false);
            stage.setHeight(stage.getHeight() + 70);
            view.setStatus("Backed up today at 9:12 am");
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(showing("#billingNav .key")).isTrue();                   // room again: the keys come back
        assertThat(cutIn("#rail")).isEmpty();
    }

    @Test
    void settingsListsStaffAddedElsewhere() {    // e.g. on another counter: they arrive by sync
        services.session().add("Asha", "2580", StaffRole.OWNER);
        open();
        clickOn("#settingsNav");
        services.session().add("Ravi", "1111", StaffRole.STAFF);
        clickOn("#billingNav");
        clickOn("#settingsNav");
        assertThat(lookup("#staffList .staff-name").queryAll()).extracting(n -> ((Labeled) n).getText())
                .containsExactly("Asha", "Ravi");
    }

    @Test
    void lockScreenFitsWithLargeText() {
        for (String name : List.of("Asha Lakshmi Narayanan", "Ravi", "Mohan", "Sita", "Abdul Rahman", "Priya")) {
            services.session().add(name, "2580", name.equals("Ravi") ? StaffRole.OWNER : StaffRole.STAFF);
        }
        services.session().lock();
        open();
        interact(() -> Theme.apply(stage.getScene(), true));            // after open(): it builds a new window
        assertThat(stage.getScene().getRoot().getStyleClass()).contains("large-text");
        clickOn("Asha Lakshmi Narayanan");
        assertThat(cutIn("#lockScreen")).isEmpty();
        Node signIn = lookup("#pinKey0").query();
        assertThat(signIn.localToScene(signIn.getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(stage.getScene().getHeight());
    }

    private List<String> cutIn(String selector) {
        WaitForAsyncUtils.waitForFxEvents();
        List<String> cut = new ArrayList<>();
        interact(() -> walk(lookup(selector).query(), cut));
        return cut;
    }

    private static void walk(Node node, List<String> cut) {
        if (!node.isVisible()) {
            return;
        }
        if (node instanceof Labeled l && l.getText() != null && !l.getText().isEmpty()
                && l.lookup(".text") instanceof Text drawn && !drawn.getText().equals(l.getText())) {
            cut.add(l.getText() + " -> " + drawn.getText());
        }
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> walk(child, cut));
        }
    }
}
