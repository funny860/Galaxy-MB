package com.medbilling.desktop;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.vision.CodeDebounce;
import com.medbilling.core.vision.FrameDecoder;
import com.medbilling.core.vision.PackBox;
import com.medbilling.core.vision.PackMatcher;
import com.medbilling.core.vision.PackPhotoRepository;
import com.medbilling.core.vision.PackSuggestion;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/**
 * The live camera beside the scan box. The codes it reads on a pack go to the bill like one scan, each pack once
 * while it is in view; a code that is not a medicine's code, such as a web link in a QR code, is not used.
 * "What is this?" suggests items from photos of packs the shop has taught; nothing is added until the pharmacist
 * taps one. "Teach this pack" keeps the picture inside the box for an item the pharmacist picks by search.
 */
final class CameraPanel extends HBox {
    static final String READY = "Hold one pack at a time inside the box, with its barcode towards the camera. "
            + "Each pack is added once.";
    static final String NOT_A_PACK_CODE = "That code is not a medicine's barcode, so nothing was added. Show the "
            + "pack's barcode, or type its name.";
    private static final int PREVIEW_WIDTH = 480;

    private final Services services;
    private final PackPhotoRepository photos;
    private final PackMatcher matcher;
    private final FrameDecoder decoder = new FrameDecoder();
    private final CodeDebounce debounce;
    private final Consumer<List<String>> onPack;
    private final Consumer<Product> onPick;

    private final ImageView preview = new ImageView();
    private final Region guide = new Region();
    private final Label message = new Label();
    private final Button identifyButton = new Button("What is this?");
    private final Button teachButton = new Button("Teach this pack");
    private final Button closeButton = new Button();

    private final AtomicInteger generation = new AtomicInteger();
    private final AtomicReference<PreviewFrame> nextPreview = new AtomicReference<>();
    private final AtomicBoolean previewPending = new AtomicBoolean();
    private volatile BufferedImage latest;
    private Thread worker;
    private WritableImage canvas;
    /** When the camera last read a medicine's code, and only other codes; used on the camera's thread only. */
    private Long packCodeAt;
    private Long otherCodesAt;
    /** A picture is showing, so there is something to look at or teach. */
    private boolean previewing;
    /** "What is this?" is still looking; its buttons stay off until the answer comes. */
    private boolean matching;
    /** The message is a note about what the camera read, shown until the next pack comes into view. */
    private boolean noting;

    /**
     * {@code onPack} gets the codes read on one pack, to be billed once; {@code onPick} the item the pharmacist
     * tapped among the suggestions.
     */
    CameraPanel(Services services, Consumer<List<String>> onPack, Consumer<Product> onPick, Runnable onClose) {
        this.services = services;
        this.photos = new PackPhotoRepository(services.db(), services.clock());
        this.matcher = new PackMatcher(photos);
        this.debounce = new CodeDebounce(services.clock());
        this.onPack = onPack;
        this.onPick = onPick;
        setId("cameraPanel");
        getStyleClass().addAll("sheet", "camera-panel");

        preview.setPreserveRatio(true);
        guide.setId("cameraGuide");
        guide.getStyleClass().add("camera-guide");
        guide.setManaged(false);
        guide.setMouseTransparent(true);
        guide.setVisible(false);
        StackPane previewBox = new StackPane(preview, guide);
        previewBox.getStyleClass().add("camera-preview");
        previewBox.setMinSize(StackPane.USE_PREF_SIZE, StackPane.USE_PREF_SIZE);
        preview.fitWidthProperty().bind(previewBox.widthProperty());
        preview.fitHeightProperty().bind(previewBox.heightProperty());
        preview.boundsInParentProperty().addListener((obs, old, now) -> placeGuide());

        message.setId("cameraMessage");
        message.getStyleClass().add("camera-message");
        message.setWrapText(true);
        message.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(message, Priority.ALWAYS);
        closeButton.setId("cameraCloseButton");
        closeButton.setGraphic(Icons.of(Feather.X));
        closeButton.getStyleClass().add("icon-button");
        closeButton.setAccessibleText("Close camera");
        closeButton.setTooltip(new Tooltip("Close camera"));
        closeButton.setOnAction(e -> onClose.run());
        HBox top = new HBox(8, message, closeButton);
        top.setAlignment(Pos.TOP_LEFT);

        identifyButton.setId("cameraIdentifyButton");
        identifyButton.setGraphic(Icons.of(Feather.SEARCH));
        identifyButton.setOnAction(e -> identify());
        teachButton.setId("cameraTeachButton");
        teachButton.setGraphic(Icons.of(Feather.CAMERA));
        teachButton.setOnAction(e -> teach());
        for (Button b : List.of(identifyButton, teachButton, closeButton)) {
            b.setMinWidth(Button.USE_PREF_SIZE);
        }
        HBox actions = new HBox(8, identifyButton, teachButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox side = new VBox(10, top, actions);
        HBox.setHgrow(side, Priority.ALWAYS);
        getChildren().addAll(previewBox, side);
    }

    /** Opens the camera on its own thread and starts reading; a camera that does not open is reported here. */
    void start(CameraSource camera) {
        int gen = generation.incrementAndGet();
        Thread previous = worker;
        latest = null;
        debounce.reset();
        packCodeAt = null;
        otherCodesAt = null;
        preview.setImage(null);
        canvas = null;
        placeGuide();
        say("Starting the camera\u2026", null);
        setReady(false);
        worker = new Thread(() -> {
            if (previous != null) {
                try {
                    previous.join(3000);     // let the last run give the camera back first
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            run(camera, gen);
        }, "medbilling-camera");
        worker.setDaemon(true);
        worker.start();
    }

    /** Stops reading and gives the camera back. */
    void stop() {
        generation.incrementAndGet();
        latest = null;
        setReady(false);
    }

    private boolean current(int gen) {
        return generation.get() == gen;
    }

    private void run(CameraSource camera, int gen) {
        try {
            camera.open();
        } catch (Exception | LinkageError e) {
            String why = e.getMessage() == null || e.getMessage().isBlank() ? "The camera did not open." : e.getMessage();
            Platform.runLater(() -> {
                if (current(gen)) {
                    say(why + " Billing works as usual with the scanner or by typing.", "error");
                }
            });
            return;
        }
        try {
            Platform.runLater(() -> {
                if (current(gen)) {
                    say(READY, null);
                }
            });
            int misses = 0;
            while (current(gen)) {
                BufferedImage frame = camera.grab();
                if (frame == null) {
                    if (++misses == 100) {
                        Platform.runLater(() -> {
                            if (current(gen)) {
                                say("The camera stopped sending pictures. Close the camera and open it again.",
                                        "error");
                            }
                        });
                    }
                    Thread.sleep(30);
                    continue;
                }
                misses = 0;
                latest = frame;
                showFrame(frame, gen);
                read(decoder.decode(frame), gen);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            Platform.runLater(() -> {
                if (current(gen)) {
                    say("The camera stopped: " + e.getMessage() + ". Close the camera and open it again.", "error");
                }
            });
        } finally {
            camera.close();
        }
    }

    /**
     * Sends a pack that has just come into view to the bill. Says once when only codes that are not a medicine's are
     * in view, unless a medicine's code was read moments ago (its barcode can drop out of focus while its QR code
     * is still read).
     */
    private void read(List<String> codes, int gen) {
        long now = services.clock().millis();
        boolean packCodeRead = codes.stream().anyMatch(CodeDebounce::isPackCode);
        if (packCodeRead) {
            packCodeAt = now;
        }
        List<String> pack = debounce.accept(codes);
        if (!pack.isEmpty()) {
            Platform.runLater(() -> {
                if (current(gen)) {
                    if (noting) {
                        say(READY, null);
                    }
                    onPack.accept(pack);
                }
            });
            return;
        }
        if (codes.isEmpty() || packCodeRead) {
            return;
        }
        boolean newlyInView = otherCodesAt == null || now - otherCodesAt > CodeDebounce.AWAY_MILLIS;
        boolean packLately = packCodeAt != null && now - packCodeAt <= CodeDebounce.AWAY_MILLIS;
        otherCodesAt = now;
        if (newlyInView && !packLately) {
            Platform.runLater(() -> {
                if (current(gen)) {
                    note(NOT_A_PACK_CODE, null);
                }
            });
        }
    }

    // ---------------------------------------------------------------- preview

    private record PreviewFrame(int gen, int width, int height, int[] pixels) {
    }

    /** Hands a small copy of the frame to the screen; frames that come faster than it draws are skipped. */
    private void showFrame(BufferedImage frame, int gen) {
        int w = Math.min(PREVIEW_WIDTH, frame.getWidth());
        int h = Math.max(1, frame.getHeight() * w / frame.getWidth());
        BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = small.createGraphics();
        g.drawImage(frame, 0, 0, w, h, null);
        g.dispose();
        nextPreview.set(new PreviewFrame(gen, w, h, ((DataBufferInt) small.getRaster().getDataBuffer()).getData()));
        if (previewPending.compareAndSet(false, true)) {
            Platform.runLater(this::paintPreview);
        }
    }

    private void paintPreview() {
        previewPending.set(false);
        PreviewFrame f = nextPreview.getAndSet(null);
        if (f == null || !current(f.gen())) {
            return;
        }
        if (canvas == null || canvas.getWidth() != f.width() || canvas.getHeight() != f.height()) {
            canvas = new WritableImage(f.width(), f.height());
            preview.setImage(canvas);
            placeGuide();
        }
        canvas.getPixelWriter().setPixels(0, 0, f.width(), f.height(), PixelFormat.getIntArgbInstance(), f.pixels(),
                0, f.width());
        setReady(true);
    }

    /** Draws the box over the picture where {@link PackBox} is, at the size the picture is shown. */
    private void placeGuide() {
        if (preview.getImage() == null) {
            guide.setVisible(false);
            return;
        }
        double w = preview.getImage().getWidth();
        double h = preview.getImage().getHeight();
        Bounds shown = preview.getBoundsInParent();
        Rectangle box = PackBox.in((int) w, (int) h);
        double sx = shown.getWidth() / w;
        double sy = shown.getHeight() / h;
        guide.resizeRelocate(shown.getMinX() + box.x * sx, shown.getMinY() + box.y * sy, box.width * sx,
                box.height * sy);
        guide.setVisible(true);
    }

    private void setReady(boolean ready) {
        previewing = ready;
        identifyButton.setDisable(!previewing || matching);
        teachButton.setDisable(!previewing || matching);
    }

    private void setMatching(boolean now) {
        matching = now;
        setReady(previewing);
    }

    // ---------------------------------------------------------------- recognising and teaching

    private void identify() {
        BufferedImage frame = latest;
        if (frame == null) {
            say("No picture yet. Hold the pack up to the camera and try again.", "error");
            return;
        }
        say("Looking at the pack\u2026", null);
        setMatching(true);
        services.background().execute(() -> {
            List<PackSuggestion> found;
            String problem = null;
            try {
                found = matcher.match(PackBox.crop(frame));
            } catch (RuntimeException e) {
                found = List.of();
                problem = e.getMessage();
            }
            List<PackSuggestion> result = found;
            String why = problem;
            Platform.runLater(() -> showSuggestions(result, why));
        });
    }

    private void showSuggestions(List<PackSuggestion> found, String problem) {
        setMatching(false);
        if (problem != null) {
            say(problem, "error");
            return;
        }
        if (found.isEmpty()) {
            say("No taught pack looks like this. Scan its code or type its name; then tap Teach this pack so it "
                    + "is suggested next time.", "error");
            return;
        }
        say(READY, null);
        pickSuggestion(services, this, found).ifPresent(onPick);
    }

    /** Shows up to three items with how well each matched; empty unless the pharmacist taps one. */
    static Optional<Product> pickSuggestion(Services services, Node owner, List<PackSuggestion> found) {
        Dialog<Product> dialog = new Dialog<>();
        if (owner.getScene() != null) {
            dialog.initOwner(owner.getScene().getWindow());
        }
        dialog.setTitle("What is this?");
        dialog.setHeaderText(null);
        Label intro = new Label("This pack looks like one of these. Check the pack, then tap the right medicine to "
                + "add one pack.");
        intro.setWrapText(true);
        VBox choices = new VBox(8, intro);
        for (PackSuggestion s : found) {
            Optional<Product> product = services.products().findById(s.productId());
            if (product.isEmpty()) {
                continue;
            }
            Product p = product.get();
            Label name = new Label(p.name());
            name.getStyleClass().add("item-name");
            Label detail = new Label(detail(p));
            detail.getStyleClass().add("muted");
            Label strength = new Label(strength(s.strength()));
            strength.getStyleClass().addAll("match-strength", "match-" + s.strength().name().toLowerCase());
            VBox text = new VBox(2, name, detail);
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox face = new HBox(12, text, strength);
            face.setAlignment(Pos.CENTER_LEFT);
            face.getStyleClass().add("pack-suggestion-face");
            strength.setMinWidth(Label.USE_PREF_SIZE);
            Button choose = new Button();
            choose.getStyleClass().add("pack-suggestion");
            choose.setGraphic(face);
            choose.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            choose.setMaxWidth(Double.MAX_VALUE);
            choose.setAccessibleText(p.name() + ", " + strength(s.strength()));
            choose.setOnAction(e -> {
                dialog.setResult(p);
                dialog.close();
            });
            choices.getChildren().add(choose);
        }
        ButtonType none = new ButtonType("None of these", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().add(none);
        dialog.getDialogPane().setContent(choices);
        dialog.setResultConverter(button -> null);
        Theme.styleLike(dialog.getDialogPane(), owner);
        dialog.getDialogPane().getStyleClass().add("pack-suggestions");
        return dialog.showAndWait();
    }

    private void teach() {
        BufferedImage frame = latest;
        if (frame == null) {
            say("No picture yet. Hold the pack up to the camera and try again.", "error");
            return;
        }
        BufferedImage inside = PackBox.crop(frame);
        ImageView photo = new ImageView(fxImage(inside));
        photo.setPreserveRatio(true);
        StackPane photoBox = new StackPane(photo);
        photoBox.getStyleClass().add("teach-photo");
        photoBox.setMinSize(StackPane.USE_PREF_SIZE, StackPane.USE_PREF_SIZE);     // the photo's size, not its own
        photo.fitWidthProperty().bind(photoBox.widthProperty());
        photo.fitHeightProperty().bind(photoBox.heightProperty());
        Optional<Product> chosen = LinkCodeDialog.pick(getScene() == null ? null : getScene().getWindow(),
                "Teach this pack", "Which medicine is this pack? Type its name, then tap it in the list. This photo "
                        + "is used to suggest it when the pack is shown to the camera again.", "Save photo",
                photoBox, services.search());
        if (chosen.isEmpty()) {
            return;
        }
        try {
            photos.save(chosen.get().id(), inside);
            say("Photo saved for " + chosen.get().name() + ". It is suggested when this pack is shown again.", "ok");
        } catch (RuntimeException e) {
            say("The photo was not saved: " + e.getMessage(), "error");
        }
    }

    // ---------------------------------------------------------------- small helpers

    /** Says something about the pack just read, beside the picture, until the next pack comes into view. */
    void note(String text, String style) {
        say(text, style);
        noting = true;
    }

    private void say(String text, String style) {
        noting = false;
        message.setText(text);
        message.getStyleClass().removeAll("message", "ok", "error");
        if (style != null) {
            message.getStyleClass().addAll("message", style);
        }
    }

    private static String strength(PackSuggestion.Strength s) {
        return switch (s) {
            case STRONG -> "Strong match";
            case FAIR -> "Fair match";
            case WEAK -> "Weak match";
        };
    }

    private static String detail(Product p) {
        String pack = p.packSize() == 1 ? "" : "pack of " + p.packSize();
        if (p.genericName().isBlank()) {
            return pack;
        }
        return pack.isEmpty() ? p.genericName() : p.genericName() + ", " + pack;
    }

    private static WritableImage fxImage(BufferedImage frame) {
        int w = Math.min(PREVIEW_WIDTH, frame.getWidth());
        int h = Math.max(1, frame.getHeight() * w / frame.getWidth());
        BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = small.createGraphics();
        g.drawImage(frame, 0, 0, w, h, null);
        g.dispose();
        WritableImage image = new WritableImage(w, h);
        image.getPixelWriter().setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(),
                ((DataBufferInt) small.getRaster().getDataBuffer()).getData(), 0, w);
        return image;
    }
}
