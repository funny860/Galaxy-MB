package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.TestData;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.text.Text;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class SettingsPaneTest extends ApplicationTest {
    private Services services;
    private final FakeCounterControl control = new FakeCounterControl();
    private final InetSocketAddress findAt = new InetSocketAddress(InetAddress.getLoopbackAddress(), 9);
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        Theme.loadFonts();
        Scene scene = new Scene(new SettingsPane(services, control, findAt), 1278, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void titleAndSaveSitInsideOneSheetLikeStockIn() {
        WaitForAsyncUtils.waitForFxEvents();
        Node title = lookup(".title").match((Labeled l) -> "Settings".equals(l.getText())).query();
        Node sheet = title.getParent();
        assertThat(sheet.getStyleClass()).as("the title sits in a white sheet").contains("sheet");
        assertThat(inside(lookup(".settings-scroll").query(), sheet)).as("the groups are in that sheet").isTrue();
        assertThat(inside(lookup("#saveSettingsButton").query(), sheet)).as("Save is in that sheet").isTrue();
        javafx.geometry.Bounds t = title.localToScene(title.getBoundsInLocal());
        assertThat(t.getMinX()).as("2em in, as Stock in's title").isCloseTo(32, org.assertj.core.data.Offset.offset(1.0));
        assertThat(t.getMinY()).as("2em down, as Stock in's title").isCloseTo(32, org.assertj.core.data.Offset.offset(1.0));
        javafx.geometry.Bounds save = lookup("#saveSettingsButton").query().localToScene(
                lookup("#saveSettingsButton").query().getBoundsInLocal());
        javafx.geometry.Bounds s = sheet.localToScene(sheet.getBoundsInLocal());
        assertThat(s.getMaxY() - save.getMaxY()).as("Save at the bottom of the sheet").isCloseTo(16,
                org.assertj.core.data.Offset.offset(1.0));
    }

    private static boolean inside(Node node, Node parent) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n == parent) {
                return true;
            }
        }
        return false;
    }

    @Test
    void savesShopProfile() {
        clickOn("#shopName").push(KeyCode.CONTROL, KeyCode.A).write("SAI MEDICALS");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().load().name()).isEqualTo("SAI MEDICALS");
        assertThat(lookup("#settingsMessage").queryLabeled().getText()).isEqualTo("Settings saved");
    }

    @Test
    void savesOpenBillTimeLimit() {
        assertThat(lookup("#draftExpiryMinutes").queryTextInputControl().getText()).isEqualTo("60");
        clickOn("#draftExpiryMinutes").push(KeyCode.CONTROL, KeyCode.A).write("30");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().draftExpiryMinutes()).isEqualTo(30);
    }

    @Test
    void badTimeLimitSavesNothing() {
        clickOn("#shopName").push(KeyCode.CONTROL, KeyCode.A).write("SAI MEDICALS");
        clickOn("#draftExpiryMinutes").push(KeyCode.CONTROL, KeyCode.A).write("an hour");
        clickOn("#saveSettingsButton");
        assertThat(lookup("#settingsMessage").queryLabeled().getText())
                .isEqualTo("Enter minutes from 0 to 1440 (0 keeps open bills until saved)");
        assertThat(services.settings().load().name()).isEqualTo("My Medical Store");
        assertThat(services.settings().draftExpiryMinutes()).isEqualTo(60);
    }

    @Test
    void largeTextAppliesAtOnce() {
        clickOn("#largeText");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().largeText()).isTrue();
        assertThat(lookup("#largeText").query().getScene().getRoot().getStyleClass()).contains("large-text");
    }

    @Test
    void addingTheFirstOwnerTurnsLoginsOnAndSignsThemIn() {
        reveal("#staffGroup");
        assertThat(lookup("#staffNote").queryLabeled().getText()).startsWith("Logins are off");
        clickOn("#staffName").write("Asha");
        clickOn("#staffPin").write("2580");
        clickOn("#staffOwner");
        clickOn("#addStaffButton");
        assertThat(services.session().loginsOn()).isTrue();
        assertThat(services.session().currentName()).isEqualTo("Asha");
        assertThat(lookup("#staffMessage").queryLabeled().getText()).isEqualTo("Added Asha");
        assertThat(lookup("#staffNote").queryLabeled().getText()).startsWith("Everyone signs in");
        clickOn("#staffName").write("Ravi");
        clickOn("#staffPin").write("11");
        clickOn("#addStaffButton");
        assertThat(lookup("#staffMessage").queryLabeled().getText()).isEqualTo("Type a PIN of 4 digits");
        clickOn("#staffPin").push(KeyCode.CONTROL, KeyCode.A).write("1111");
        clickOn("#addStaffButton");
        assertThat(services.session().staff().all()).extracting(Staff::name, Staff::role)
                .containsExactly(tuple("Asha", StaffRole.OWNER), tuple("Ravi", StaffRole.STAFF));
        assertThat(lookup("#staffList .staff-name").queryAllAs(Labeled.class)).extracting(Labeled::getText)
                .containsExactly("Asha", "Ravi");
    }

    @Test
    void theLastOwnerStaysAndStaffCanBeRemovedOrGetANewPin() {
        Staff asha = services.session().add("Asha", "2580", StaffRole.OWNER);
        Staff ravi = services.session().add("Ravi", "1111", StaffRole.STAFF);
        interact(() -> stage.getScene().setRoot(new SettingsPane(services, control, findAt)));
        reveal("#staffGroup");
        clickOn(lookup("#staffList .remove-staff").nth(0).queryButton());
        clickOn("Remove Asha");
        assertThat(lookup("#staffMessage").queryLabeled().getText())
                .isEqualTo("Asha is the only owner. Add another owner first.");
        reveal("#staffList");
        clickOn(lookup("#staffList .change-pin").nth(1).queryButton());
        write("2222");
        clickOn("Save PIN");
        assertThat(services.session().staff().pinMatches(ravi.id(), "2222")).isTrue();
        reveal("#staffList");
        clickOn(lookup("#staffList .remove-staff").nth(1).queryButton());
        clickOn("Remove Ravi");
        assertThat(services.session().staff().all()).containsExactly(asha);
        assertThat(lookup("#staffList .staff-name").queryAllAs(Labeled.class)).extracting(Labeled::getText)
                .containsExactly("Asha");
    }

    @Test
    void staffGroupIsShownWholeInLargeText() {
        services.session().add("Asha Lakshmi Narayanan", "2580", StaffRole.OWNER);
        services.session().add("Ravi", "1111", StaffRole.STAFF);
        interact(() -> {
            stage.getScene().setRoot(new SettingsPane(services, control, findAt));
            Theme.apply(stage.getScene(), true);
            stage.setWidth(1226);
        });
        WaitForAsyncUtils.waitForFxEvents();
        List<String> cut = new ArrayList<>();
        interact(() -> walk(lookup("#staffGroup").query(), cut));
        assertThat(cut).isEmpty();
    }

    /** Scrolls the settings page so the node's top is in view, as someone would. */
    private void reveal(String selector) {
        WaitForAsyncUtils.waitForFxEvents();
        interact(() -> {
            ScrollPane scroll = lookup(".settings-scroll").query();
            Node node = lookup(selector).query();
            double y = scroll.getContent().sceneToLocal(node.localToScene(node.getBoundsInLocal())).getMinY();
            double room = scroll.getContent().getBoundsInLocal().getHeight() - scroll.getViewportBounds().getHeight();
            scroll.setVvalue(room <= 0 ? 0 : Math.min(1, y / room));
        });
        WaitForAsyncUtils.waitForFxEvents();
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

    @Test
    void countersAreSetHereToo() {
        assertThat(lookup("#allowJoinToggle").tryQuery()).isPresent();
        assertThat(lookup("#joinButton").tryQuery()).isPresent();
    }

    @Test
    void shopDetailsAreReadOnlyOnAJoinedCounter() {
        interact(() -> {
            services.settings().setCounter(2, CounterRole.JOINED);
            stage.getScene().setRoot(new SettingsPane(services, control, findAt));
        });
        assertThat(lookup("#shopName").query().isDisabled()).isTrue();
        assertThat(lookup("#draftExpiryMinutes").query().isDisabled()).isTrue();
        assertThat(lookup("#shopDetailsNote").queryLabeled().getText())
                .isEqualTo("Shop details are changed on the main counter.");
        long before = services.changes().lastSeq();
        services.settings().put("shop.name", "SAI MEDICALS");      // arrives from the main counter meanwhile
        clickOn("#largeText");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().largeText()).isTrue();
        assertThat(services.settings().load().name()).isEqualTo("SAI MEDICALS");
        assertThat(services.changes().lastSeq()).isEqualTo(before + 1);   // only the name that arrived
    }
}
