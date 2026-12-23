package com.medbilling.desktop;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.vision.CodeDebounce;
import com.medbilling.core.vision.PackBox;
import com.medbilling.core.vision.PackMatcher;
import com.medbilling.core.vision.PackPhotoRepository;
import com.medbilling.core.vision.PackSuggestion;
import com.medbilling.core.vision.PhoneCameraServer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/**
 * A phone on the shop Wi-Fi as this counter's camera: shows the code the phone scans to open its page, and bills the
 * packs it photographs. Each photo is one pack, read with the same rules as the webcam; a photo with no code asks
 * "What is this?" and adds nothing until the pharmacist taps a suggestion.
 */
final class PhonePanel extends VBox {
    static final String HELP = "Scan this with the phone's camera, then take photos of packs.";
    static final String NO_CODE = "No code found: choose on the counter";
    static final String NOT_KNOWN = "No code found, and no taught pack looks like this. Scan it on the counter.";

    private final Services services;
    private final PackMatcher matcher;
    private final Function<List<String>, String> onPack;
    private final Consumer<Product> onPick;
    private final PhoneCameraServer server;
    private final Label message = new Label();
    private final VBox body = new VBox(8);

    /**
     * {@code onPack} bills the codes read in one photo and says what happened; {@code onPick} adds the item the
     * pharmacist tapped among the suggestions.
     */
    PhonePanel(Services services, Function<List<String>, String> onPack, Consumer<Product> onPick,
            Runnable onStop) {
        this.services = services;
        this.matcher = new PackMatcher(new PackPhotoRepository(services.db(), services.clock()));
        this.onPack = onPack;
        this.onPick = onPick;
        this.server = new PhoneCameraServer(this::photo);
        setId("phonePanel");
        getStyleClass().addAll("sheet", "phone-panel");

        Label title = new Label("Use a phone");
        title.getStyleClass().add("phone-title");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Button stop = new Button("Stop using the phone");
        stop.setId("phoneStopButton");
        stop.setGraphic(Icons.of(Feather.X));
        stop.setMinWidth(Button.USE_PREF_SIZE);
        stop.setOnAction(e -> onStop.run());
        HBox top = new HBox(8, title, gap, stop);
        top.setAlignment(Pos.CENTER_LEFT);
        message.setId("phoneMessage");
        message.setWrapText(true);
        getChildren().addAll(top, body, message);
    }

    /** Starts the phone's page on the given port, with a new address, and shows how to open it. */
    void start(int port, Supplier<List<String>> hosts) {
        body.getChildren().clear();
        say(null, null);
        List<String> found = hosts.get();
        if (found.isEmpty()) {
            say("This counter is not on a network. Connect it to the shop Wi-Fi, then try again.", "error");
            return;
        }
        try {
            server.start(port);
        } catch (IOException e) {
            say("The phone could not be started: " + e.getMessage() + ". Close other copies of MedBilling on this "
                    + "PC, then try again.", "error");
            return;
        }
        List<String> addresses = server.addresses(found);
        ImageView qr = new ImageView(qr(addresses.get(0), 200));
        qr.setId("phoneQr");
        qr.setAccessibleText("Code for the phone to scan");
        Label help = new Label(HELP);
        help.setId("phoneHelp");
        help.setWrapText(true);
        VBox text = new VBox(6, help);
        for (int i = 0; i < addresses.size(); i++) {
            Label address = new Label(addresses.get(i));
            address.setId(i == 0 ? "phoneAddress" : "phoneAddress" + (i + 1));
            address.getStyleClass().add("phone-address");
            address.setWrapText(true);
            text.getChildren().add(address);
        }
        if (addresses.size() > 1) {
            Label more = new Label("This counter is on more than one network. If the code does not open, type "
                    + "the address that starts like the phone's Wi-Fi address.");
            more.getStyleClass().add("muted");
            more.setWrapText(true);
            text.getChildren().add(more);
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(16, qr, text);
        row.setAlignment(Pos.CENTER_LEFT);
        body.getChildren().add(row);
    }

    /** Stops the phone's page and forgets its address; safe to call twice. */
    void stop() {
        server.stop();
        body.getChildren().clear();
    }

    /** One photo from the phone, on the server's thread: one pack billed, or suggestions shown on the counter. */
    private String photo(BufferedImage image, List<String> codes) {
        if (codes.stream().anyMatch(CodeDebounce::isPackCode)) {
            CompletableFuture<String> said = new CompletableFuture<>();
            Platform.runLater(() -> {
                try {
                    said.complete(onPack.apply(codes));
                } catch (RuntimeException e) {
                    said.complete(e.getMessage());
                }
            });
            try {
                return said.get(50, TimeUnit.SECONDS);
            } catch (Exception e) {
                return "Answer the question on the counter.";
            }
        }
        List<PackSuggestion> found;
        try {
            found = matcher.match(PackBox.crop(image));
        } catch (RuntimeException e) {
            return e.getMessage();
        }
        if (found.isEmpty()) {
            Platform.runLater(() -> say(NOT_KNOWN, "error"));
            return NOT_KNOWN;
        }
        Platform.runLater(() -> {
            say(NO_CODE + ".", null);
            CameraPanel.pickSuggestion(services, this, found).ifPresent(onPick);
            say(null, null);
        });
        return NO_CODE;
    }

    private void say(String text, String style) {
        message.setText(text == null ? "" : text);
        message.setVisible(text != null);
        message.setManaged(text != null);
        message.getStyleClass().removeAll("message", "ok", "error");
        if (style != null) {
            message.getStyleClass().addAll("message", style);
        }
    }

    private static WritableImage qr(String text, int size) {
        BitMatrix bits;
        try {
            bits = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
                    Map.of(EncodeHintType.MARGIN, 2));
        } catch (WriterException e) {
            throw new IllegalStateException(e);
        }
        WritableImage image = new WritableImage(bits.getWidth(), bits.getHeight());
        PixelWriter w = image.getPixelWriter();
        for (int y = 0; y < bits.getHeight(); y++) {
            for (int x = 0; x < bits.getWidth(); x++) {
                w.setArgb(x, y, bits.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        return image;
    }
}
