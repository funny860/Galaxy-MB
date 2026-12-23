package com.medbilling.desktop;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.sync.CounterInfo;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Saves a picture of every screen, to look at by eye. Runs only when asked:
 * {@code -Dscreenshots=<folder>}.
 */
@EnabledIfSystemProperty(named = "screenshots", matches = ".+")
class ScreenshotsTest extends ApplicationTest {
    private final FakeCounterControl control = new FakeCounterControl();
    private Stage stage;
    private Scene scene;
    private Services services;
    private Path out;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        out = Path.of(System.getProperty("screenshots"));
        services = Services.create(TestData.seededDb(), CLOCK, new FakePrintGateway(), Runnable::run);
        services.customers().remember("9848012345", "Ravi Kumar");
        BillDraft saved = new BillDraft(services.batches(), CLOCK);
        saved.setCustomer("9848011111", "Sita Devi");
        saved.addProduct(DOLO, 10);
        services.bills().finalizeBill(saved);
        BillDraft waiting = services.drafts().newDraft();       // a second customer's bill, left open
        waiting.setCustomer("9000000001", "Sita");
        waiting.addProduct(COFREX, 1);
        control.counters = List.of(
                new CounterInfo(2, "Counter by the door", LocalDateTime.of(2026, 12, 17, 13, 58)));
        Theme.loadFonts();
        MainView view = MedBillingApp.buildMainView(services, control,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 9));
        view.setStatus(StatusText.of(CounterRole.STANDALONE, 1, 0, null, TODAY.atTime(9, 12), TODAY));
        scene = new Scene(view, 1366, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void everyScreen() throws IOException {
        Files.createDirectories(out);
        clickOn("#newBillButton");
        clickOn("#phoneField").write("98480 12345").type(KeyCode.ENTER);
        write("dolo").type(KeyCode.ENTER).write("2").type(KeyCode.ENTER);
        write("cefix").type(KeyCode.ENTER).type(KeyCode.ENTER);
        write("cofrex").type(KeyCode.ENTER).type(KeyCode.ENTER);
        assertThat(lookup("#lines").queryTableView().getItems()).hasSize(3);
        save("billing");

        interact(() -> Theme.apply(scene, true));
        save("billing-large");
        interact(() -> Theme.apply(scene, false));

        clickOn("#scanField").write("dolo");
        save("billing-search");
        push(KeyCode.CONTROL, KeyCode.A).type(KeyCode.BACK_SPACE);   // Esc here would offer to discard the bill

        clickOn("#stockinNav");
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-1");
        Path csv = Files.writeString(out.resolve("invoice.csv"), StockInPaneTest.CSV);
        StockInPane stockIn = lookup(".stock-in-pane").query();
        interact(() -> stockIn.loadFile(csv));
        Files.delete(csv);
        save("stock-in");

        clickOn("#billsNav");
        clickOn(lookup("#billsTable .table-row-cell").nth(0).queryAs(javafx.scene.Node.class));
        save("bills");

        clickOn("#settingsNav");
        save("settings");
        clickOn("#allowJoinToggle");
        interact(() -> lookup(".settings-scroll").queryAs(ScrollPane.class).setVvalue(1.0));
        save("counters");

        clickOn("#itemsNav");
        clickOn(lookup("#itemsTable .table-row-cell").nth(0).queryAs(javafx.scene.Node.class));
        save("items");
        clickOn(lookup("#batchesTable .table-row-cell").nth(0).queryAs(javafx.scene.Node.class));
        clickOn("#correctStockButton");
        save("correct-stock");
        clickOn("#cancelCorrectionButton");

        clickOn("#stockinNav");
        clickOn("#typeBillButton");
        save("stock-in-typed");

        clickOn("#billsNav");
        clickOn("#dayEndViewButton");
        save("day-end");
        clickOn("#billsViewButton");

        services.session().add("Asha", "2580", StaffRole.OWNER);   // logins on: the lock screen and the Lock button
        services.session().add("Ravi", "1111", StaffRole.STAFF);
        clickOn("#settingsNav");
        interact(() -> lookup(".settings-scroll").queryAs(ScrollPane.class).setVvalue(1.0));
        save("settings-staff");
        clickOn("#lockButton");
        save("lock-screen");
        clickOn("Asha");
        write("2580");
        interact(() -> Theme.apply(scene, true));
        clickOn("#billingNav");
        save("billing-large-logins");
        assertThat(out.resolve("billing-large-logins.png")).exists();
    }

    /** The window and any popup over it (suggestions, discounts), as the person sees them. */
    private static void draw(Graphics2D g, Window w, double left, double top) {
        BufferedImage picture = SwingFXUtils.fromFXImage(w.getScene().snapshot(null), null);
        g.drawImage(picture, (int) Math.round(w.getX() + w.getScene().getX() - left),
                (int) Math.round(w.getY() + w.getScene().getY() - top), null);
    }

    private void save(String name) {
        WaitForAsyncUtils.waitForFxEvents();
        BufferedImage[] image = new BufferedImage[1];
        interact(() -> {
            BufferedImage base = SwingFXUtils.fromFXImage(scene.snapshot(null), null);
            Graphics2D g = base.createGraphics();
            double left = stage.getX() + scene.getX();
            double top = stage.getY() + scene.getY();
            for (Window w : Window.getWindows()) {                 // dialogs, then popups over them
                if (w != stage && !(w instanceof PopupWindow) && w.isShowing() && w.getScene() != null) {
                    draw(g, w, left, top);
                }
            }
            for (Window w : Window.getWindows()) {
                if (w instanceof PopupWindow && w.isShowing() && w.getScene() != null) {
                    draw(g, w, left, top);
                }
            }
            g.dispose();
            image[0] = base;
        });
        try {
            ImageIO.write(image[0], "png", out.resolve(name + ".png").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
