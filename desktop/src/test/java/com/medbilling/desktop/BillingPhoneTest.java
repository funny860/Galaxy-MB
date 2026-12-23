package com.medbilling.desktop;

import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.vision.TestImages.code;
import static com.medbilling.core.vision.TestImages.onBusyBackground;
import static com.medbilling.core.vision.TestImages.pack;
import static com.medbilling.core.vision.TestImages.photographed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.google.zxing.BarcodeFormat;
import com.medbilling.core.TestData;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.vision.PackPhotoRepository;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class BillingPhoneTest extends ApplicationTest {
    private static final BufferedImage DOLO_PACK = pack("DOLO 650", "Paracetamol Tablets IP 650 mg",
            "Micro Labs Ltd", new Color(25, 85, 170), 11);

    private final HttpClient http = HttpClient.newHttpClient();
    private Services services;
    private BillingPane pane;
    private Scene scene;

    @Override
    public void start(Stage stage) {
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        Theme.loadFonts();
        pane = new BillingPane(services);
        pane.setPhoneNetwork(0, () -> List.of("127.0.0.1"));
        scene = new Scene(pane, 1366, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @AfterEach
    void stopPhone() {
        interact(() -> pane.stopPhone());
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

    private String address() {
        return lookup("#phoneAddress").queryLabeled().getText();
    }

    private static byte[] jpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }

    private CompletableFuture<HttpResponse<String>> send(BufferedImage photo) throws IOException {
        return http.sendAsync(HttpRequest.newBuilder(URI.create(address() + "/photo"))
                .header("Content-Type", "image/jpeg").POST(HttpRequest.BodyPublishers.ofByteArray(jpeg(photo)))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String reply(CompletableFuture<HttpResponse<String>> sent) {
        waitUntil(sent::isDone);
        return sent.join().body();
    }

    @Test
    void usingAPhoneShowsACodeToScanAndTheAddress() throws Exception {
        clickOn("#phoneButton");

        waitUntil(() -> lookup("#phoneQr").tryQuery().isPresent());
        assertThat(lookup("#phoneQr").queryAs(ImageView.class).getImage()).isNotNull();
        assertThat(address()).matches("http://127\\.0\\.0\\.1:\\d+/p/[A-Za-z0-9_-]{22,}");
        assertThat(lookup("#phoneHelp").queryLabeled().getText())
                .isEqualTo("Scan this with the phone's camera, then take photos of packs.");
        HttpResponse<String> page = http.send(HttpRequest.newBuilder(URI.create(address())).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(page.body()).contains("Take a photo of the pack");
    }

    @Test
    void aPhotoOfAKnownPacksBarcodeAddsItOnce() throws Exception {
        clickOn("#phoneButton");
        waitUntil(() -> lookup("#phoneAddress").tryQuery().isPresent());

        String said = reply(send(onBusyBackground(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140),
                1200, 900, 300, 300, 3)));

        assertThat(said).isEqualTo("Added DOLO 650 TAB");
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 10));
    }

    @Test
    void theSamePhotoSentTwiceAddsTwoPacks() throws Exception {
        clickOn("#phoneButton");
        waitUntil(() -> lookup("#phoneAddress").tryQuery().isPresent());
        BufferedImage photo = onBusyBackground(code(BarcodeFormat.EAN_13, "8901234567890", 360, 140),
                1200, 900, 300, 300, 3);

        assertThat(reply(send(photo))).isEqualTo("Added DOLO 650 TAB");
        assertThat(reply(send(photo))).isEqualTo("Added DOLO 650 TAB");

        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("DOLO 650 TAB", 20));
    }

    @Test
    void aPhotoWithNoCodeShowsSuggestionsAndAddsNothing() throws Exception {
        new PackPhotoRepository(services.db(), services.clock()).save(DOLO.id(), DOLO_PACK);
        clickOn("#phoneButton");
        waitUntil(() -> lookup("#phoneAddress").tryQuery().isPresent());

        String said = reply(send(photographed(DOLO_PACK, 0.8, 12, 0.9, 4)));

        assertThat(said).isEqualTo("No code found: choose on the counter");
        waitUntil(() -> lookup(".pack-suggestion").tryQuery().isPresent());
        assertThat(lookup(".pack-suggestion .item-name").queryLabeled().getText()).isEqualTo("DOLO 650 TAB");
        assertThat(lines()).isEmpty();
        Node first = lookup(".pack-suggestion").query();
        clickOn(first);
        assertThat(lines()).extracting(BillLine::productName).containsExactly("DOLO 650 TAB");
    }

    @Test
    void stoppingMakesTheAddressStopWorking() {
        clickOn("#phoneButton");
        waitUntil(() -> lookup("#phoneAddress").tryQuery().isPresent());
        String address = address();

        clickOn("#phoneStopButton");

        assertThat(lookup("#phoneAddress").tryQuery()).isEmpty();
        assertThatThrownBy(() -> http.send(HttpRequest.newBuilder(URI.create(address)).build(),
                HttpResponse.BodyHandlers.ofString())).isInstanceOf(IOException.class);
    }

    @Test
    void thePhonePanelFitsWithLargeText() {
        interact(() -> Theme.apply(scene, true));
        clickOn("#phoneButton");
        waitUntil(() -> lookup("#phoneAddress").tryQuery().isPresent());

        Node panel = lookup("#phonePanel").query();
        assertThat(ScreenChecks.cutIn(List.of(panel))).isEmpty();
        Button stop = lookup("#phoneStopButton").queryButton();
        assertThat(stop.getHeight()).isGreaterThanOrEqualTo(stop.getFont().getSize() * 2.75 - 0.5);
        assertThat(stop.localToScene(stop.getBoundsInLocal()).getMaxY()).isLessThanOrEqualTo(768);
        javafx.scene.control.Labeled save = lookup("#saveButton").queryAs(javafx.scene.control.Labeled.class);
        assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY()).isLessThanOrEqualTo(768);
    }
}
