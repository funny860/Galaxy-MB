package com.medbilling.desktop;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.vision.TestImages.code;
import static com.medbilling.core.vision.TestImages.gs1;
import static com.medbilling.core.vision.TestImages.onBusyBackground;
import static com.medbilling.core.vision.TestImages.pack;
import static com.medbilling.core.vision.TestImages.photographed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.google.zxing.BarcodeFormat;
import com.medbilling.core.TestData;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.vision.CameraSetting;
import com.medbilling.core.vision.PackPhotoRepository;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class BillingCameraTest extends ApplicationTest {
    private static final BufferedImage DOLO_PACK = pack("DOLO 650", "Paracetamol Tablets IP 650 mg",
            "Micro Labs Ltd", new Color(25, 85, 170), 11);

    private final FakeCamera camera = new FakeCamera();
    private Services services;
    private BillingPane pane;
    private Scene scene;
    private int cameraAsked = -2;
    /** While true, work sent to the background waits in {@link #held} instead of running at once. */
    private volatile boolean holdBackground;
    private final List<Runnable> held = new ArrayList<>();

    @Override
    public void start(Stage stage) {
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), work -> {
            if (holdBackground) {
                synchronized (held) {
                    held.add(work);
                }
            } else {
                work.run();
            }
        });
        Theme.loadFonts();
        pane = new BillingPane(services);
        pane.setCameras(index -> {
            cameraAsked = index;
            return camera;
        });
        scene = new Scene(pane, 1366, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    private List<BillLine> lines() {
        return lookup("#lines").queryTableView().getItems().stream().map(BillLine.class::cast).toList();
    }

    private static void waitUntil(BooleanSupplier condition) {
        try {
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, condition::getAsBoolean);
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError("Timed out waiting", e);
        }
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static BufferedImage onCounter(BufferedImage code) {
        return onBusyBackground(code, 640, 480, 140, 150, 3);
    }

    /** Two codes side by side on one pack, or on two packs held up together. */
    private static BufferedImage onCounter(BufferedImage left, BufferedImage right) {
        BufferedImage frame = onBusyBackground(left, 1000, 520, 40, 160, 3);
        Graphics2D g = frame.createGraphics();
        g.drawImage(right, 600, 120, null);
        g.dispose();
        return frame;
    }

    private static final String QR_LINK = "https://verify.example.in/p?u=AB12CD34EF";

    private void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void aWebLinkInAPacksQrCodeIsNeitherLinkedNorBilled() {
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.QR_CODE, QR_LINK, 240, 240),
                code(BarcodeFormat.EAN_13, "8901234567890", 360, 140)));
        waitUntil(() -> lines().size() == 1 || lookup("#linkSearch").tryQuery().isPresent());
        pause(800);
        assertThat(lookup("#linkSearch").tryQuery()).as("no question about the web link").isEmpty();
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 10));
        assertThat(services.barcodes().findProductId(QR_LINK)).isEmpty();
    }

    @Test
    void aWebLinkAlreadyLinkedToAMedicineIsNotBilledFromTheCamera() {
        services.barcodes().link(QR_LINK, DOLO.id());          // linked by hand before, or on another counter
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.QR_CODE, QR_LINK, 240, 240),
                code(BarcodeFormat.EAN_13, "8901234567890", 360, 140)));
        waitUntil(() -> lines().size() == 1);
        pause(800);
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 10));
    }

    @Test
    void aWebLinkOnItsOwnSaysItWasNotUsed() {
        clickOn("#cameraButton");
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().equals(CameraPanel.READY));
        camera.show(onCounter(code(BarcodeFormat.QR_CODE, QR_LINK, 240, 240)));
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().equals(CameraPanel.NOT_A_PACK_CODE));
        assertThat(lookup("#linkSearch").tryQuery()).isEmpty();
        camera.show(onCounter(code(BarcodeFormat.QR_CODE, QR_LINK, 240, 240),
                code(BarcodeFormat.EAN_13, "8901234567890", 360, 140)));
        waitUntil(() -> lines().size() == 1);
        assertThat(lookup("#cameraMessage").queryLabeled().getText()).isEqualTo(CameraPanel.READY);
        camera.show(onCounter(code(BarcodeFormat.QR_CODE, QR_LINK, 240, 240)));    // its barcode drops out of focus
        pause(800);
        assertThat(lookup("#cameraMessage").queryLabeled().getText()).as("the pack was added")
                .isEqualTo(CameraPanel.READY);
    }

    @Test
    void cameraWordsAreWholeWithLargeText() {
        interact(() -> Theme.apply(scene, true));
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.QR_CODE, QR_LINK, 240, 240)));
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().equals(CameraPanel.NOT_A_PACK_CODE));
        pause(300);
        assertThat(ScreenChecks.cutIn(List.of(lookup("#cameraPanel").query()))).isEmpty();
        camera.show(new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB));
        pause(1_600);
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140),
                code(BarcodeFormat.CODE_128, "MB0000003", 300, 120)));
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().startsWith("Two medicines"));
        pause(300);                                            // the panel takes its new height on the next pulse
        assertThat(ScreenChecks.cutIn(List.of(lookup("#cameraPanel").query()))).isEmpty();
        Labeled save = lookup("#saveButton").queryAs(Labeled.class);
        assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY()).isLessThanOrEqualTo(768);
        clickOn("#cameraTeachButton");
        Node dialog = lookup(".dialog-pane").query();
        assertThat(ScreenChecks.cutIn(List.of(dialog))).isEmpty();
        assertThat(dialog.getScene().getWindow().getHeight()).isLessThanOrEqualTo(768);
        type(KeyCode.ESCAPE);
    }

    @Test
    void aPackWithTwoProductCodesIsAddedOnce() {
        services.barcodes().link("18901234567897", DOLO.id());   // the carton's own GTIN, linked to the same item
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140),
                gs1(BarcodeFormat.DATA_MATRIX, "0118901234567897" + "10DL1", 180, 180)));
        waitUntil(() -> !lines().isEmpty());
        pause(800);
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 10));
    }

    @Test
    void twoMedicinesReadTogetherAddOnePackAndSaySo() {
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140),
                code(BarcodeFormat.CODE_128, "MB0000003", 300, 120)));
        waitUntil(() -> !lines().isEmpty());
        pause(800);
        assertThat(lines()).hasSize(1);
        String added = lines().get(0).productName();
        String other = added.equals("DOLO 650 TAB") ? "COFREX SYRUP 100ML" : "DOLO 650 TAB";
        assertThat(lookup("#cameraMessage").queryLabeled().getText()).startsWith("Two medicines were in view")
                .contains(added).contains(other);
    }

    @Test
    void aPackShownWhileTheLinkQuestionIsOpenIsAddedAfterIt() {
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "890999999999", 360, 140)));
        waitUntil(() -> lookup("#linkSearch").tryQuery().isPresent());
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140)));
        pause(800);                                            // the camera reads DOLO while the question is open
        clickOn("#linkSearch").write("cofrex").type(KeyCode.ENTER);
        pause(800);
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("COFREX SYRUP 100ML", 1), tuple("DOLO 650 TAB", 10));
    }

    @Test
    void aCodeShownToTheCameraAddsOnePackOnce() throws InterruptedException {
        clickOn("#cameraButton");
        assertThat(cameraAsked).isZero();                                      // camera 1 unless chosen
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140)));
        waitUntil(() -> lines().size() == 1);
        Thread.sleep(800);                                                     // still in view: not again
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 10));
    }

    @Test
    void aGs1DataMatrixBillsTheBatchItNames() {
        services.batches().insert(DOLO.id(), "DL2", java.time.YearMonth.of(2027, 9),
                com.medbilling.core.money.Money.ofPaise(3020), com.medbilling.core.money.Money.ZERO, 50);
        clickOn("#cameraButton");
        camera.show(onCounter(gs1(BarcodeFormat.DATA_MATRIX, "0108901234567890" + "10DL2", 180, 180)));
        waitUntil(() -> lines().size() == 1);
        assertThat(lines()).extracting(BillLine::batchNo).containsExactly("DL2");
    }

    @Test
    void anUnknownCodeFromTheCameraIsLinkedOnceLikeAScan() {
        clickOn("#cameraButton");
        camera.show(onCounter(code(BarcodeFormat.EAN_13, "890999999999", 360, 140)));
        waitUntil(() -> lookup("#linkSearch").tryQuery().isPresent());
        clickOn("#linkSearch").write("cofrex").type(KeyCode.ENTER);
        waitUntil(() -> lines().size() == 1);
        assertThat(services.barcodes().findProductId("8909999999994")).contains(COFREX.id());
        assertThat(lines()).extracting(BillLine::productName).containsExactly("COFREX SYRUP 100ML");
    }

    @Test
    void whenNoCameraOpensThePanelSaysSoAndBillingGoesOn() {
        camera.openFailure = "Camera 1 did not open. Check that it is plugged in and not in use by another "
                + "program, or choose another camera in Settings.";
        clickOn("#cameraButton");
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().contains("did not open"));
        assertThat(lookup("#cameraMessage").query().isVisible()).isTrue();
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);
        assertThat(lines()).extracting(BillLine::productName).containsExactly("COFREX SYRUP 100ML");
    }

    @Test
    void whatIsThisSuggestsThePackAndAddsItOnlyWhenTapped() {
        new PackPhotoRepository(services.db(), services.clock()).save(DOLO.id(), DOLO_PACK);
        clickOn("#cameraButton");
        camera.show(photographed(DOLO_PACK, 0.8, 12, 0.9, 4));
        waitUntil(() -> !lookup("#cameraIdentifyButton").queryButton().isDisabled());
        clickOn("#cameraIdentifyButton");
        waitUntil(() -> lookup(".pack-suggestion").tryQuery().isPresent());
        assertThat(lines()).isEmpty();
        Node first = lookup(".pack-suggestion").query();
        assertThat(lookup(".pack-suggestion .item-name").queryLabeled().getText()).isEqualTo("DOLO 650 TAB");
        assertThat(lookup(".pack-suggestion .match-strength").queryLabeled().getText()).endsWith("match");
        clickOn(first);
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 10));
    }

    @Test
    void anUntaughtPackIsNotGuessed() {
        clickOn("#cameraButton");
        camera.show(photographed(DOLO_PACK, 0.8, 12, 0.9, 4));
        waitUntil(() -> !lookup("#cameraIdentifyButton").queryButton().isDisabled());
        clickOn("#cameraIdentifyButton");
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().startsWith("No taught pack"));
        assertThat(lookup(".pack-suggestion").tryQuery()).isEmpty();
        assertThat(lines()).isEmpty();
    }

    @Test
    void teachThisPackSavesThePhotoForThePickedItem() {
        clickOn("#cameraButton");
        camera.show(photographed(DOLO_PACK, 1.0, 0, 1.0, 4));
        waitUntil(() -> !lookup("#cameraTeachButton").queryButton().isDisabled());
        clickOn("#cameraTeachButton");
        clickOn("#linkSearch").write("cefix");
        clickOn(resultNamed("CEFIX 200 TAB"));
        clickOn("#linkOk");
        PackPhotoRepository photos = new PackPhotoRepository(services.db(), services.clock());
        assertThat(photos.countFor(CEFIX.id())).isEqualTo(1);
        assertThat(lookup("#cameraMessage").queryLabeled().getText()).startsWith("Photo saved for CEFIX 200 TAB");
    }

    @Test
    void theTeachWindowSaysWhatItsListIsFor() {
        clickOn("#cameraButton");
        waitUntil(() -> !lookup("#cameraTeachButton").queryButton().isDisabled());
        clickOn("#cameraTeachButton");
        assertThat(lookup("#linkResultsEmpty").queryLabeled().getText())
                .isEqualTo("Medicines matching what you type show here");
        clickOn("#linkSearch").write("qqzzx");
        assertThat(lookup("#linkResultsEmpty").queryLabeled().getText())
                .isEqualTo("No medicine matches \"qqzzx\". Check the spelling, or add it at Stock in.");
        assertThat(lookup("#linkResultsEmpty").query().isVisible()).isTrue();
        type(KeyCode.ESCAPE);
    }

    private Node resultNamed(String name) {
        return lookup("#linkResults .list-cell").match((Labeled cell) -> cell.getText() != null
                && cell.getText().startsWith(name)).query();
    }

    @Test
    void teachingWaitsForThePharmacistToPickTheItem() {
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);      // COFREX is on the bill, selected
        clickOn("#cameraButton");
        waitUntil(() -> !lookup("#cameraTeachButton").queryButton().isDisabled());
        clickOn("#cameraTeachButton");
        assertThat(lookup("#linkSearch").queryTextInputControl().getText()).as("search starts empty").isEmpty();
        assertThat(lookup("#linkOk").query().isDisabled()).isTrue();
        clickOn("#linkSearch").write("cefix");
        assertThat(lookup("#linkOk").query().isDisabled()).as("found, but not picked yet").isTrue();
        clickOn(resultNamed("CEFIX 200 TAB"));
        assertThat(lookup("#linkOk").query().isDisabled()).isFalse();
        clickOn("#linkOk");
        PackPhotoRepository photos = new PackPhotoRepository(services.db(), services.clock());
        assertThat(photos.countFor(CEFIX.id())).isEqualTo(1);
        assertThat(photos.countFor(COFREX.id())).isZero();
    }

    @Test
    void whatIsThisStaysOffUntilTheMatchIsDone() {
        clickOn("#cameraButton");
        camera.show(photographed(DOLO_PACK, 0.8, 12, 0.9, 4));
        waitUntil(() -> !lookup("#cameraIdentifyButton").queryButton().isDisabled());
        holdBackground = true;
        clickOn("#cameraIdentifyButton");
        pause(500);                                            // many preview frames are drawn meanwhile
        assertThat(lookup("#cameraIdentifyButton").queryButton().isDisabled()).as("while matching").isTrue();
        List<Runnable> work;
        synchronized (held) {
            work = List.copyOf(held);
            held.clear();
        }
        holdBackground = false;
        work.forEach(Runnable::run);
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().startsWith("No taught pack"));
        assertThat(lookup("#cameraIdentifyButton").queryButton().isDisabled()).as("after matching").isFalse();
    }

    @Test
    void aBoxOnThePictureShowsWhereToHoldThePack() {
        clickOn("#cameraButton");
        camera.show(new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB));
        waitUntil(() -> lookup("#cameraGuide").tryQuery().map(Node::isVisible).orElse(false));
        javafx.geometry.Bounds box = lookup("#cameraGuide").query().localToScene(
                lookup("#cameraGuide").query().getBoundsInLocal());
        javafx.geometry.Bounds picture = lookup(".camera-preview").query().localToScene(
                lookup(".camera-preview").query().getBoundsInLocal());
        assertThat(box.getWidth()).isGreaterThan(picture.getWidth() / 3);
        assertThat(picture.contains(box)).isTrue();
        assertThat(lookup("#cameraMessage").queryLabeled().getText()).contains("inside the box");
    }

    @Test
    void teachingKeepsOnlyWhatIsInsideTheBox() throws java.io.IOException {
        clickOn("#cameraButton");
        camera.show(onBusyBackground(DOLO_PACK, 1280, 720, 360, 160, 7));
        waitUntil(() -> !lookup("#cameraTeachButton").queryButton().isDisabled());
        clickOn("#cameraTeachButton");
        clickOn("#linkSearch").write("dolo");
        clickOn(resultNamed("DOLO 650 TAB"));
        clickOn("#linkOk");
        byte[] jpeg = new PackPhotoRepository(services.db(), services.clock()).all().get(0).jpeg();
        BufferedImage stored = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
        java.awt.Rectangle box = com.medbilling.core.vision.PackBox.in(1280, 720);
        assertThat(stored.getWidth()).isEqualTo(box.width);
        assertThat(stored.getHeight()).isEqualTo(box.height);
    }

    @Test
    void whatIsThisLooksOnlyInsideTheBox() {
        new PackPhotoRepository(services.db(), services.clock()).save(DOLO.id(), DOLO_PACK);
        clickOn("#cameraButton");
        camera.show(onBusyBackground(DOLO_PACK, 1920, 480, 40, 40, 8));          // held up beside the box
        waitUntil(() -> !lookup("#cameraIdentifyButton").queryButton().isDisabled());
        clickOn("#cameraIdentifyButton");
        waitUntil(() -> lookup("#cameraMessage").queryLabeled().getText().startsWith("No taught pack")
                || lookup(".pack-suggestion").tryQuery().isPresent());
        assertThat(lookup(".pack-suggestion").tryQuery()).isEmpty();
    }

    @Test
    void closingTheCameraLetsItGo() {
        clickOn("#cameraButton");
        waitUntil(() -> camera.open);
        clickOn("#cameraCloseButton");
        waitUntil(() -> !camera.open);
        assertThat(lookup("#cameraPanel").tryQuery()).isEmpty();
    }

    @Test
    void theCameraButtonIsHiddenWhenThisCounterHasNoCamera() {
        CameraSetting.set(services.settings(), CameraSetting.NONE);
        interact(() -> scene.setRoot(new BillingPane(services)));
        assertThat(lookup("#cameraButton").query().isVisible()).isFalse();
    }

    @Test
    void cameraControlsFitWithLargeText() {
        interact(() -> Theme.apply(scene, true));
        clickOn("#cameraButton");
        waitUntil(() -> camera.open);
        for (String id : List.of("#cameraIdentifyButton", "#cameraTeachButton", "#cameraCloseButton")) {
            Button b = lookup(id).queryButton();
            assertThat(b.getHeight()).as(id).isGreaterThanOrEqualTo(b.getFont().getSize() * 2.75 - 0.5);
            assertThat(b.getWidth()).as(id).isGreaterThanOrEqualTo(b.prefWidth(-1) - 0.5);
            assertThat(b.localToScene(b.getBoundsInLocal()).getMaxY()).as(id).isLessThanOrEqualTo(768);
        }
        Labeled save = lookup("#saveButton").queryAs(Labeled.class);
        assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY()).isLessThanOrEqualTo(768);
    }
}
