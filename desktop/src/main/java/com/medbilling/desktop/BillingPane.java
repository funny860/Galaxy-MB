package com.medbilling.desktop;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.BillTotals;
import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.customer.Phone;
import com.medbilling.core.money.Money;
import com.medbilling.core.scan.ScanResolver;
import com.medbilling.core.scan.ScanResult;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.Quantity;
import com.medbilling.core.vision.CameraSetting;
import com.medbilling.core.vision.PhoneCameraServer;
import com.medbilling.core.vision.CodeDebounce;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import org.kordamp.ikonli.feather.Feather;

/** The counter's billing screen: open bills on top, the bill being built on the left, customer and totals right. */
public final class BillingPane extends BorderPane implements LineActions {
    private static final DateTimeFormatter STARTED = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter CHIP_DAY = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH);
    private static final String EMPTY_HINT = "Scan a pack, or type a medicine name above";
    private static final String NEXT_HINT = "Scan the next pack, or type its name above";

    private final Services services;
    private BillDraft draft;
    private Product pending;

    private final HBox openBills = new HBox(8);
    private final Button newBillButton = keyedButton("New bill", Feather.PLUS, "F2");
    private final TextField scanField = new TextField();
    private final Button qtyMinus = iconButton(Feather.MINUS, "One less");
    private final TextField qtyField = new TextField("1");
    private final Button qtyPlus = iconButton(Feather.PLUS, "One more");
    private final Button addButton = new Button("Add");
    private final ListView<Product> suggestions = new ListView<>();
    private final Popup suggestionPopup = new Popup();
    private final HBox scanBar;
    private final Label messageLabel = new Label();
    private final Label billTitle = new Label();
    private final Label billInfo = new Label();
    private final Button discountAllButton = keyedButton("Discount on all", Feather.PERCENT, "Ctrl F8");
    private final Button discardButton = keyedButton("Discard bill", Feather.TRASH_2, null);
    private final BillLinesTable lines;
    private final Label emptyHint = new Label(EMPTY_HINT);
    private final TextField phoneField = new TextField();
    private final TextField nameField = new TextField();
    private final Label returningLabel = new Label("Returning customer");
    private final PrescriptionPanel prescriptionPanel = new PrescriptionPanel();
    private final MoneyLabel itemsTotal = new MoneyLabel();
    private final MoneyLabel discountTotal = new MoneyLabel();
    private final MoneyLabel gstTotal = new MoneyLabel();
    private final MoneyLabel roundOff = new MoneyLabel();
    private final MoneyLabel totalLabel = new MoneyLabel();
    private final Button saveButton = keyedButton("Save and print", Feather.PRINTER, "F10");
    private final Button saveNoPrintButton = new Button("Save without printing");
    private final Button cameraButton = iconButton(Feather.CAMERA, "Camera");
    private final Button phoneButton = iconButton(Feather.SMARTPHONE, "Use a phone");
    private PhonePanel phonePanel;
    private int phonePort = PhoneCameraServer.PORT;
    private Supplier<List<String>> phoneHosts = PhoneCameraServer::lanAddresses;
    private IntFunction<CameraSource> cameras = OpenCvCamera::new;
    private CameraPanel cameraPanel;
    /** A pack from the camera is being added, perhaps with a question open about its code. */
    private boolean cameraCodeOpen;
    /** The codes of the pack being added from the camera. */
    private List<String> cameraPackCodes = List.of();
    /** Packs the camera read while a question about another pack was open; added once it is answered. */
    private final Deque<List<String>> cameraWaiting = new ArrayDeque<>();
    private final ToggleGroup payGroup = new ToggleGroup();

    public BillingPane(Services services) {
        this.services = services;
        getStyleClass().add("billing-pane");
        lines = new BillLinesTable(this, services.clock());
        lines.setDetails(this::detailFor);

        openBills.setId("openBills");
        openBills.setAlignment(Pos.CENTER_LEFT);
        newBillButton.setId("newBillButton");
        newBillButton.setOnAction(e -> newBill());
        HBox top = new HBox(12, openBills, newBillButton);
        top.getStyleClass().add("open-bills-bar");
        top.setAlignment(Pos.CENTER_LEFT);
        setTop(top);

        scanBar = buildScanBar();
        messageLabel.setId("messageLabel");
        messageLabel.getStyleClass().add("message");
        messageLabel.setMaxWidth(Double.MAX_VALUE);
        messageLabel.setVisible(false);
        messageLabel.setManaged(false);

        VBox left = new VBox(10, scanBar, messageLabel, buildBillSheet());
        left.getStyleClass().add("billing-left");
        HBox.setHgrow(left, Priority.ALWAYS);
        VBox right = buildCustomerSheet();
        HBox body = new HBox(16, left, right);
        body.getStyleClass().add("billing-body");
        setCenter(body);

        addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);

        List<BillDraft> open = services.drafts().open();
        show(open.isEmpty() ? services.drafts().newDraft() : open.get(0));
        Platform.runLater(() -> (draft.isEmpty() ? phoneField : scanField).requestFocus());

        removeIdleBills();
        Timeline idle = new Timeline(new KeyFrame(javafx.util.Duration.seconds(60), e -> removeIdleBills()));
        idle.setCycleCount(Animation.INDEFINITE);
        idle.play();
        sceneProperty().addListener((obs, old, scene) -> {   // a screen replaced after joining stops its timer
            if (scene == null) {
                idle.stop();
            } else {
                idle.play();
            }
        });
    }

    /** Closes open bills nobody has touched for the time set in Settings. */
    public void removeIdleBills() {
        int minutes = services.settings().draftExpiryMinutes();
        List<BillDraft> removed = services.drafts().removeIdle(Duration.ofMinutes(minutes));
        if (removed.isEmpty()) {
            return;
        }
        ok("Removed " + removed.size() + (removed.size() == 1 ? " open bill" : " open bills")
                + " untouched for " + minutes + " minutes");
        if (removed.contains(draft)) {
            showNext(0);
        } else {
            refreshChips();
        }
    }

    // ---------------------------------------------------------------- layout

    private HBox buildScanBar() {
        scanField.setId("scanField");
        scanField.setPromptText("Scan a pack or type a medicine name");
        scanField.getStyleClass().add("scan-field");
        scanField.setAccessibleText("Scan or search");
        Node barcode = Icons.barcode();
        barcode.setMouseTransparent(true);
        StackPane.setAlignment(barcode, Pos.CENTER_LEFT);
        StackPane.setMargin(barcode, new Insets(0, 0, 0, 14));
        StackPane scanBox = new StackPane(scanField, barcode);
        setUpCameraButton(scanBox, barcode);
        HBox.setHgrow(scanBox, Priority.ALWAYS);

        qtyMinus.setId("qtyMinus");
        qtyPlus.setId("qtyPlus");
        qtyField.setId("qtyField");
        qtyField.getStyleClass().add("qty-field");
        qtyField.setPrefColumnCount(3);
        qtyField.setAccessibleText("Quantity: packs, or loose units like 5t");
        qtyField.setTooltip(new Tooltip("Packs, or loose units like 5t"));
        addButton.setId("addButton");
        addButton.getStyleClass().add("primary");
        addButton.setGraphic(Icons.of(Feather.PLUS));

        qtyMinus.setOnAction(e -> stepQty(-1));
        qtyPlus.setOnAction(e -> stepQty(1));
        addButton.setOnAction(e -> addFromButton());
        scanField.setOnAction(e -> submitScan());
        qtyField.setOnAction(e -> submitQty());
        scanField.textProperty().addListener((obs, old, now) -> updateSuggestions(now));
        scanField.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.UP) {
                moveSuggestion(e.getCode() == KeyCode.DOWN ? 1 : -1);
                e.consume();
            }
        });

        suggestions.setId("suggestions");
        suggestions.setFocusTraversable(false);
        suggestions.setCellFactory(list -> new SuggestionCell());
        suggestions.setPrefHeight(320);
        Label help = new Label("Click a medicine to add it, or use \u2191 \u2193 and Enter. Typos still match.");
        help.getStyleClass().add("muted");
        help.setWrapText(true);
        VBox popupBox = new VBox(6, suggestions, help);
        popupBox.getStyleClass().addAll("sheet", "suggestions-popup");
        suggestionPopup.getContent().add(popupBox);
        suggestionPopup.setAutoHide(false);
        suggestionPopup.setHideOnEscape(false);
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene != null) {
                scene.focusOwnerProperty().addListener((o, was, now) -> {
                    if (now != null && !isInside(now, scanBar)) {
                        suggestionPopup.hide();
                    }
                });
            }
        });

        setUpPhoneButton();
        HBox bar = new HBox(8, scanBox, phoneButton, qtyMinus, qtyField, qtyPlus, addButton);
        bar.getStyleClass().add("scan-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private VBox buildBillSheet() {
        billTitle.setId("billTitle");
        billTitle.getStyleClass().add("title");
        billInfo.getStyleClass().add("muted");
        VBox titles = new VBox(2, billTitle, billInfo);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        discountAllButton.setId("discountAllButton");
        discountAllButton.setOnAction(e -> pickDiscountForAll());
        discardButton.setId("discardButton");
        discardButton.getStyleClass().add("danger");
        discardButton.setOnAction(e -> discard(draft));
        discountAllButton.setMinWidth(Region.USE_PREF_SIZE);   // the title gives way first
        discardButton.setMinWidth(Region.USE_PREF_SIZE);
        titles.setMinWidth(0);
        HBox header = new HBox(10, titles, spacer, discountAllButton, discardButton);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(lines, Priority.ALWAYS);
        lines.setMinHeight(120);

        emptyHint.setId("emptyHint");
        emptyHint.getStyleClass().add("hint");
        emptyHint.setMaxWidth(Double.MAX_VALUE);
        emptyHint.setAlignment(Pos.CENTER);

        HBox keys = new HBox(6, muted("Keys for the selected line:"), key("F4"), muted("quantity"), key("F8"),
                muted("discount"), key("Del"), muted("remove"), key("Esc"), muted("clear search"));
        keys.setAlignment(Pos.CENTER_LEFT);
        keys.getStyleClass().add("keys-strip");

        VBox sheet = new VBox(10, header, lines, emptyHint, keys);
        sheet.getStyleClass().addAll("sheet", "bill-sheet");
        VBox.setVgrow(sheet, Priority.ALWAYS);
        return sheet;
    }

    private VBox buildCustomerSheet() {
        phoneField.setId("phoneField");
        phoneField.setPromptText("10-digit mobile");
        phoneField.setAccessibleText("Customer phone");
        nameField.setId("nameField");
        nameField.setPromptText("Customer name");
        nameField.setAccessibleText("Customer name");
        phoneField.setOnAction(e -> submitPhone());
        phoneField.focusedProperty().addListener((obs, was, now) -> {   // tapped away without Enter
            if (!now) {
                lookUpTypedPhone();
            }
        });
        nameField.setOnAction(e -> submitName());
        VBox phoneBox = labelled("Phone", phoneField);
        VBox nameBox = labelled("Name", nameField);
        phoneField.getStyleClass().add("phone-field");   // room for all ten digits; the name takes the rest
        phoneBox.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(nameBox, Priority.ALWAYS);
        nameBox.setPrefWidth(1);
        HBox customer = new HBox(8, phoneBox, nameBox);

        returningLabel.setId("returningLabel");
        returningLabel.getStyleClass().add("returning");
        returningLabel.setGraphic(Icons.of(Feather.CHECK_CIRCLE));
        showReturning(false);

        GridPane totals = new GridPane();
        totals.getStyleClass().add("totals");
        totals.setVgap(6);
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setHgrow(Priority.ALWAYS);
        ColumnConstraints amountCol = new ColumnConstraints();
        amountCol.setHalignment(HPos.RIGHT);
        totals.getColumnConstraints().addAll(labelCol, amountCol);
        itemsTotal.setId("itemsTotal");
        discountTotal.setId("discountTotal");
        gstTotal.setId("gstTotal");
        roundOff.setId("roundOff");
        roundOff.setSigned(true);
        totalLabel.setId("totalLabel");
        totalLabel.getStyleClass().add("amount-due");
        totals.addRow(0, muted("Items at MRP"), itemsTotal);
        totals.addRow(1, muted("Discount"), discountTotal);
        totals.addRow(2, muted("GST included"), gstTotal);
        totals.addRow(3, muted("Round off"), roundOff);
        Separator rule = new Separator();
        totals.add(rule, 0, 4, 2, 1);
        Label collect = new Label("To collect");
        collect.getStyleClass().add("semibold");
        collect.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox due = new HBox(8, collect, gap, totalLabel);   // outside the grid: its size sets no column width
        due.setAlignment(Pos.CENTER_LEFT);

        saveButton.setId("saveButton");
        saveButton.getStyleClass().add("primary");
        saveButton.setMaxWidth(Double.MAX_VALUE);
        saveButton.setDefaultButton(false);
        saveButton.setOnAction(e -> save(true));
        saveNoPrintButton.setId("saveNoPrintButton");
        saveNoPrintButton.setMaxWidth(Double.MAX_VALUE);
        saveNoPrintButton.setOnAction(e -> save(false));

        VBox who = new VBox(10, customer, returningLabel, prescriptionPanel);
        ScrollPane whoScroll = new ScrollPane(who);
        whoScroll.getStyleClass().add("customer-scroll");
        whoScroll.setFitToWidth(true);
        whoScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        whoScroll.setMinHeight(0);
        VBox.setVgrow(whoScroll, Priority.ALWAYS);
        VBox sheet = new VBox(10, whoScroll, totals, due, buildPaymentBar(), saveButton, saveNoPrintButton);
        sheet.getStyleClass().addAll("sheet", "customer-sheet");
        return sheet;
    }

    /** Cash, UPI or Card, chosen beside Save; one is always chosen, and a new bill starts on Cash. */
    private HBox buildPaymentBar() {
        Label paidBy = new Label("Paid by");
        paidBy.getStyleClass().addAll("muted", "field-label");
        paidBy.setMinWidth(Region.USE_PREF_SIZE);
        HBox bar = new HBox(6, paidBy);
        bar.getStyleClass().add("pay-mode");
        bar.setAlignment(Pos.CENTER_LEFT);
        for (PaymentMode mode : PaymentMode.values()) {
            ToggleButton b = new ToggleButton(mode.label());
            b.setId("pay" + mode.label().charAt(0) + mode.label().substring(1).toLowerCase(Locale.ENGLISH));
            b.setUserData(mode);
            b.setToggleGroup(payGroup);
            b.setAccessibleText("Paid by " + mode.label());
            b.setMaxWidth(Double.MAX_VALUE);
            b.setMinWidth(Region.USE_PREF_SIZE);
            HBox.setHgrow(b, Priority.ALWAYS);
            bar.getChildren().add(b);
        }
        payGroup.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) {
                if (old != null) {
                    old.setSelected(true);                     // tapping the chosen mode keeps it
                }
            } else if (draft != null && draft.paymentMode() != now.getUserData()) {
                draft.setPaymentMode((PaymentMode) now.getUserData());
            }
        });
        return bar;
    }

    private void showPaymentMode(PaymentMode mode) {
        payGroup.getToggles().stream().filter(t -> t.getUserData() == mode).findFirst()
                .ifPresent(t -> t.setSelected(true));
    }

    // ---------------------------------------------------------------- open bills

    private void show(BillDraft d) {
        draft = d;
        pending = null;
        showPaymentMode(d.paymentMode());
        qtyField.setText("1");
        phoneField.setText(d.customerPhone());
        nameField.setText(d.customerName());
        showReturning(!d.customerPhone().isEmpty() && services.customers().nameFor(d.customerPhone()).isPresent());
        refresh(d.lines().size() - 1);
    }

    private void switchTo(BillDraft d) {
        show(d);
        (d.isEmpty() ? phoneField : scanField).requestFocus();
    }

    private void newBill() {
        show(services.drafts().newDraft());
        phoneField.requestFocus();
    }

    private void switchByOffset(int index) {
        List<BillDraft> open = services.drafts().open();
        if (index >= 0 && index < open.size()) {
            switchTo(open.get(index));
        }
    }

    /** After the bill on screen was closed: the open bill now at {@code index}, else the last, else a new one. */
    private void showNext(int index) {
        List<BillDraft> open = services.drafts().open();
        if (open.isEmpty()) {
            newBill();
            return;
        }
        BillDraft next = open.get(Math.min(Math.max(index, 0), open.size() - 1));
        show(next);
        (next.isEmpty() ? phoneField : scanField).requestFocus();
    }

    private void discard(BillDraft d) {
        if (!d.isEmpty()) {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Discard this bill?", ButtonType.OK,
                    ButtonType.CANCEL);
            confirm.setHeaderText(null);
            confirm.setTitle("Discard bill");
            if (getScene() != null) {
                confirm.initOwner(getScene().getWindow());
            }
            Theme.styleLike(confirm.getDialogPane(), this);
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                return;
            }
        }
        int index = services.drafts().open().indexOf(d);
        services.drafts().close(d);
        if (d == draft) {
            showNext(index);
        } else {
            refreshChips();
        }
    }

    private void refreshChips() {
        List<BillDraft> open = services.drafts().open();
        LocalDate today = LocalDate.now(services.clock());
        openBills.getChildren().clear();
        for (int i = 0; i < open.size(); i++) {
            BillDraft d = open.get(i);
            Money payable = d.totals().payable();
            Label number = new Label(Integer.toString(i + 1));
            number.getStyleClass().add("chip-number");
            Label label = new Label(d.label());
            label.getStyleClass().add("chip-label");
            MoneyLabel amount = new MoneyLabel();
            amount.setAmount(payable);
            HBox face = new HBox(8, number, label, amount);
            face.setAlignment(Pos.CENTER_LEFT);

            ToggleButton button = new ToggleButton(d.label());
            button.getStyleClass().add("bill-chip-button");
            button.setGraphic(face);
            button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            String started = d.createdAt().toLocalDate().isBefore(today)
                    ? " (" + d.createdAt().format(CHIP_DAY) + ")" : "";
            button.setAccessibleText((i + 1) + ". " + d.label() + "  \u20B9" + payable.toIndianString() + started);
            button.setSelected(d == draft);
            button.setOnAction(e -> {
                button.setSelected(true);
                if (d != draft) {
                    switchTo(d);
                }
            });

            Button close = new Button();
            close.getStyleClass().add("bill-chip-close");
            close.setGraphic(Icons.of(Feather.X));
            close.setTooltip(new Tooltip("Discard bill"));
            close.setAccessibleText("Discard bill " + (i + 1));
            close.setOnAction(e -> discard(d));

            HBox chip = new HBox(2, button, close);
            chip.getStyleClass().add("bill-chip");
            if (d == draft) {
                chip.getStyleClass().add("current");
            }
            chip.setAlignment(Pos.CENTER_LEFT);
            openBills.getChildren().add(chip);
        }
    }

    // ---------------------------------------------------------------- customer

    private void submitPhone() {
        String text = phoneField.getText();
        try {
            if (text.isBlank()) {
                draft.setCustomer("", nameField.getText());
                showReturning(false);
                refreshHeader();
                scanField.requestFocus();
                return;
            }
            String phone = Phone.normalize(text);
            phoneField.setText(phone);
            Optional<String> known = services.customers().nameFor(phone);
            if (known.isPresent()) {
                nameField.setText(known.get());
                draft.setCustomer(phone, known.get());
                showReturning(true);
                refresh(selectedLine());
                scanField.requestFocus();
            } else {
                nameField.clear();
                draft.setCustomer(phone, "");
                showReturning(false);
                refresh(selectedLine());
                nameField.requestFocus();
            }
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
        }
    }

    /** Fills in a returning customer's name for a phone typed without Enter; moves no focus and shows no error. */
    private void lookUpTypedPhone() {
        String phone;
        try {
            phone = Phone.normalize(phoneField.getText());
        } catch (IllegalArgumentException e) {
            return;   // saving says what is wrong
        }
        if (phone.isEmpty() || (phone.equals(draft.customerPhone()) && !nameField.getText().isBlank())) {
            return;
        }
        phoneField.setText(phone);
        Optional<String> known = services.customers().nameFor(phone);
        if (known.isPresent() && nameField.getText().isBlank()) {
            nameField.setText(known.get());
        }
        draft.setCustomer(phone, nameField.getText());
        showReturning(known.isPresent());
        refresh(selectedLine());
    }

    private void submitName() {
        try {
            draft.setCustomer(phoneField.getText(), nameField.getText());
            refresh(selectedLine());
            scanField.requestFocus();
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            phoneField.requestFocus();
        }
    }

    private void showReturning(boolean known) {
        returningLabel.setVisible(known);
        returningLabel.setManaged(known);
    }

    // ---------------------------------------------------------------- scanning and searching

    private void updateSuggestions(String text) {
        pending = null;
        if (text == null || text.isBlank() || ScanResolver.looksLikeCode(text)) {
            suggestions.getItems().clear();
            suggestionPopup.hide();
            return;
        }
        suggestions.getItems().setAll(services.search().search(text.strip(), 20));
        if (suggestions.getItems().isEmpty()) {
            suggestionPopup.hide();
            return;
        }
        suggestions.getSelectionModel().select(0);
        suggestions.scrollTo(0);
        showSuggestionPopup();
    }

    private void showSuggestionPopup() {
        if (getScene() == null || getScene().getWindow() == null || !getScene().getWindow().isShowing()) {
            return;
        }
        Node content = suggestionPopup.getContent().get(0);
        Theme.styleLike((VBox) content, this);
        Bounds b = scanField.localToScreen(scanField.getBoundsInLocal());
        ((VBox) content).setPrefWidth(b.getWidth());
        int rows = Math.min(suggestions.getItems().size(), 5);
        suggestions.setPrefHeight(rows * 64 + 4);
        if (!suggestionPopup.isShowing()) {
            suggestionPopup.show(getScene().getWindow(), b.getMinX(), b.getMaxY() + 4);
        } else {
            suggestionPopup.setX(b.getMinX());
            suggestionPopup.setY(b.getMaxY() + 4);
        }
    }

    private void moveSuggestion(int by) {
        if (suggestions.getItems().isEmpty()) {
            return;
        }
        int i = Math.max(0, Math.min(suggestions.getItems().size() - 1,
                suggestions.getSelectionModel().getSelectedIndex() + by));
        suggestions.getSelectionModel().select(i);
        suggestions.scrollTo(i);
    }

    private Optional<Product> pickedSuggestion() {
        Product selected = suggestions.getSelectionModel().getSelectedItem();
        if (selected != null) {
            return Optional.of(selected);
        }
        return suggestions.getItems().stream().findFirst();
    }

    /** Enter in the scan box. */
    private void submitScan() {
        String text = scanField.getText().strip();
        if (text.isEmpty()) {
            return;
        }
        Optional<Product> picked = pickedSuggestion();
        try {
            ScanResult result = services.scanner().resolve(text);
            if (handleHit(result, text)) {
                return;
            }
            if (picked.isEmpty()) {
                error("Nothing found for '" + text + "'");
                clearScan();
                return;
            }
            clearScan();
            pending = picked.get();
            scanField.setPromptText(pending.name() + ": how many?");
            qtyField.setText("1");
            qtyField.requestFocus();
            qtyField.selectAll();
        } catch (RuntimeException e) {
            error(e.getMessage());
            clearScan();
        }
    }

    /** Enter in the quantity box. */
    private void submitQty() {
        if (pending != null) {
            Product p = pending;
            addProduct(p, qtyField.getText());
        } else {
            addFromButton();
        }
    }

    /** The Add button: like Enter, but a picked suggestion is added at once with the quantity shown. */
    private void addFromButton() {
        String text = scanField.getText().strip();
        if (text.isEmpty()) {
            if (pending != null) {
                addProduct(pending, qtyField.getText());
            }
            return;
        }
        Optional<Product> picked = pickedSuggestion();
        try {
            if (handleHit(services.scanner().resolve(text), text)) {
                return;
            }
            if (picked.isEmpty()) {
                error("Nothing found for '" + text + "'");
                clearScan();
                return;
            }
            addProduct(picked.get(), qtyField.getText());
        } catch (RuntimeException e) {
            error(e.getMessage());
            clearScan();
        }
    }

    /** Adds one pack for a scanned code; false when the text is a name to search for. */
    private boolean handleHit(ScanResult result, String text) {
        switch (result) {
            case ScanResult.BatchHit hit -> {
                Batch batch = services.batches().findById(hit.batchId()).orElseThrow();
                Product product = services.products().findById(batch.productId()).orElseThrow();
                change(() -> draft.addBatch(product, batch, product.packSize()));
                return true;
            }
            case ScanResult.ProductHit hit -> {
                Product product = services.products().findById(hit.productId()).orElseThrow();
                change(() -> draft.addProduct(product, product.packSize()));
                return true;
            }
            case ScanResult.Unknown unknown -> {
                if (!ScanResolver.looksLikeCode(text)) {
                    return false;
                }
                clearScan();
                Optional<Product> chosen = LinkCodeDialog.show(getScene().getWindow(), unknown.code(),
                        services.search());
                if (chosen.isPresent()) {
                    services.barcodes().link(unknown.code(), chosen.get().id());
                    change(() -> draft.addProduct(chosen.get(), chosen.get().packSize()));
                } else {
                    scanField.requestFocus();
                }
                return true;
            }
        }
    }

    private void addProduct(Product product, String quantity) {
        try {
            int units = Quantity.parseUnits(quantity, product.packSize());
            change(() -> draft.addProduct(product, units));
        } catch (RuntimeException e) {
            error(e.getMessage());
            clearScan();
        }
    }

    /** Applies a change that adds to the bill, selects the line it touched and gets ready for the next scan. */
    private void change(Runnable add) {
        List<BillLine> before = draft.lines();
        try {
            add.run();
            hideMessage();
        } catch (RuntimeException e) {
            error(e.getMessage());
        }
        List<BillLine> after = draft.lines();
        int touched = after.size() - 1;
        for (int i = 0; i < after.size(); i++) {
            if (i >= before.size() || !after.get(i).equals(before.get(i))) {
                touched = i;
                break;
            }
        }
        refresh(touched);
        clearScan();
    }

    private void clearScan() {
        pending = null;
        scanField.setPromptText("Scan a pack or type a medicine name");
        scanField.clear();
        qtyField.setText("1");
        suggestionPopup.hide();
        scanField.requestFocus();
    }

    private void stepQty(int by) {
        int n;
        try {
            n = Integer.parseInt(qtyField.getText().strip());
        } catch (NumberFormatException e) {
            n = 1;
        }
        qtyField.setText(Integer.toString(Math.max(1, n + by)));
    }

    // ---------------------------------------------------------------- lines

    @Override
    public void setUnits(int index, int units) {
        try {
            draft.setUnits(index, units);
            hideMessage();
        } catch (RuntimeException e) {
            error(e.getMessage());
        }
        refresh(index);
    }

    @Override
    public void typeUnits(int index, String text) {
        if (index < 0 || index >= draft.lines().size()) {
            return;
        }
        try {
            draft.setUnits(index, Quantity.parseUnits(text, draft.lines().get(index).packSize()));
            hideMessage();
        } catch (RuntimeException e) {
            error(e.getMessage());
        }
        refresh(index);
        scanField.requestFocus();
    }

    @Override
    public void editDiscount(int index, Node anchor) {
        lines.getSelectionModel().select(index);
        DiscountPicker.show(anchor, bp -> {
            try {
                draft.setLineDiscount(index, bp);
            } catch (RuntimeException e) {
                error(e.getMessage());
            }
            refresh(index);
            scanField.requestFocus();
        });
    }

    @Override
    public void remove(int index) {
        if (index < 0 || index >= draft.lines().size()) {
            return;
        }
        draft.removeLine(index);
        refresh(Math.min(index, draft.lines().size() - 1));
        scanField.requestFocus();
    }

    private void pickDiscountForAll() {
        if (draft.isEmpty()) {
            return;
        }
        DiscountPicker.show(discountAllButton, bp -> {
            try {
                draft.setAllDiscounts(bp);
            } catch (RuntimeException e) {
                error(e.getMessage());
            }
            refresh(selectedLine());
            scanField.requestFocus();
        });
    }

    private int selectedLine() {
        int i = lines.getSelectionModel().getSelectedIndex();
        return i >= 0 ? i : draft.lines().size() - 1;
    }

    private String detailFor(BillLine line) {
        String generic = services.products().findById(line.productId()).map(Product::genericName).orElse("");
        return describe(generic, line.packSize());
    }

    private static String describe(String generic, int packSize) {
        if (packSize == 1) {
            return generic;
        }
        return generic.isBlank() ? "pack of " + packSize : generic + ", pack of " + packSize;
    }

    // ---------------------------------------------------------------- keys

    private void onKey(KeyEvent e) {
        KeyCode code = e.getCode();
        if (e.isShortcutDown()) {
            if (code == KeyCode.F8) {
                pickDiscountForAll();
                e.consume();
            } else if (code == KeyCode.TAB) {
                List<BillDraft> open = services.drafts().open();
                switchByOffset((open.indexOf(draft) + 1) % Math.max(1, open.size()));
                e.consume();
            } else if (code.isDigitKey() && code != KeyCode.DIGIT0 && code != KeyCode.NUMPAD0) {
                switchByOffset(Integer.parseInt(code.getChar().replaceAll("\\D", "")) - 1);
                e.consume();
            }
            return;
        }
        switch (code) {
            case F2 -> {
                newBill();
                e.consume();
            }
            case F4 -> {
                lines.focusQuantity(selectedLine());
                e.consume();
            }
            case F8 -> {
                int i = selectedLine();
                if (i >= 0) {
                    lines.discountButton(i).ifPresent(button -> editDiscount(i, button));
                }
                e.consume();
            }
            case F10 -> {
                saveButton.fire();
                e.consume();
            }
            case DELETE -> {
                Node focus = getScene() == null ? null : getScene().getFocusOwner();
                boolean editingText = focus instanceof TextInputControl t && !t.getText().isEmpty();
                if (!editingText && !draft.isEmpty()) {
                    remove(selectedLine());
                    e.consume();
                }
            }
            case ESCAPE -> {
                Node focus = getScene() == null ? null : getScene().getFocusOwner();
                if (pending != null && focus == qtyField) {
                    clearScan();
                    e.consume();
                } else if (focus == scanField) {
                    if (scanField.getText().isEmpty()) {
                        discard(draft);
                    } else {
                        clearScan();
                    }
                    e.consume();
                }
            }
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- saving

    private void save(boolean print) {
        try {
            draft.setCustomer(phoneField.getText(), nameField.getText());
            if (draft.needsRegisterDetails()) {
                draft.setPrescription(prescriptionPanel.read());
            }
            List<String> missing = draft.missingPrescriptionFields();
            if (!missing.isEmpty()) {
                prescriptionPanel.showFor(draft);
                error("Missing: " + String.join(", ", missing));
                prescriptionPanel.markMissing(missing);
                return;
            }
            BillDraft saved = draft;
            int index = services.drafts().open().indexOf(saved);
            Bill bill = services.bills().finalizeBill(saved, services.session().currentName());
            services.drafts().close(saved);
            String done = "Saved bill " + bill.billNo();
            ok(done);
            if (print) {
                ShopProfile shop = services.settings().load();
                services.background().execute(() -> {
                    try {
                        services.printing().printReceipt(bill, shop);
                        Platform.runLater(() -> ok(done));
                    } catch (RuntimeException e) {
                        Platform.runLater(() -> error(done + ". Printing failed: " + e.getMessage()));
                    }
                });
            }
            List<BillDraft> open = services.drafts().open();
            if (open.isEmpty()) {
                newBill();
            } else {
                show(open.get(Math.min(Math.max(index, 0), open.size() - 1)));
                scanField.requestFocus();
            }
        } catch (RuntimeException e) {
            error(e.getMessage());
        }
    }

    // ---------------------------------------------------------------- refreshing

    private void refresh(int select) {
        List<BillLine> current = draft.lines();
        lines.getItems().setAll(current);
        if (!current.isEmpty()) {
            int i = select < 0 || select >= current.size() ? current.size() - 1 : select;
            lines.getSelectionModel().select(i);
        }
        BillTotals t = draft.totals();
        itemsTotal.setAmount(t.gross());
        discountTotal.setAmount(t.discount().negate());
        Money gst = Money.ZERO;
        for (GstSlab slab : t.gstSlabs()) {
            gst = gst.plus(slab.cgst()).plus(slab.sgst());
        }
        gstTotal.setAmount(gst);
        roundOff.setAmount(t.roundOff());
        totalLabel.setAmount(t.payable());
        emptyHint.setText(current.isEmpty() ? EMPTY_HINT : NEXT_HINT);
        discountAllButton.setDisable(current.isEmpty());
        prescriptionPanel.showFor(draft);
        refreshHeader();
        refreshChips();
    }

    private void refreshHeader() {
        if (!draft.customerName().isEmpty()) {
            billTitle.setText("Bill for " + draft.customerName());
        } else if (!draft.customerPhone().isEmpty()) {
            billTitle.setText("Bill for " + draft.customerPhone());
        } else {
            billTitle.setText("Walk-in bill");
        }
        int n = draft.lines().size();
        billInfo.setText(n + (n == 1 ? " item" : " items") + ". Started "
                + draft.createdAt().format(STARTED).toLowerCase(Locale.ENGLISH) + ".");
    }

    private void ok(String text) {
        message(text, "ok");
    }

    private void error(String text) {
        message(text == null || text.isBlank() ? "Something went wrong" : text, "error");
    }

    private void message(String text, String style) {
        messageLabel.setText(text);
        messageLabel.getStyleClass().removeAll("ok", "error");
        messageLabel.getStyleClass().add(style);
        messageLabel.setVisible(true);
        messageLabel.setManaged(true);
    }

    private void hideMessage() {
        if ("error".equals(messageClass())) {
            messageLabel.setVisible(false);
            messageLabel.setManaged(false);
        }
    }

    private String messageClass() {
        return messageLabel.getStyleClass().contains("error") ? "error" : "ok";
    }

    // ---------------------------------------------------------------- camera

    /** Where camera pictures come from, by camera number from 0; tests give a fake. */
    void setCameras(IntFunction<CameraSource> cameras) {
        this.cameras = cameras;
    }

    /** The camera button sits in the scan box where the barcode sign is, so the scan box keeps its width. */
    private void setUpCameraButton(StackPane scanBox, Node barcode) {
        cameraButton.setId("cameraButton");
        cameraButton.getStyleClass().add("scan-camera");
        StackPane.setAlignment(cameraButton, Pos.CENTER_LEFT);
        scanBox.getChildren().add(cameraButton);
        barcode.visibleProperty().bind(cameraButton.visibleProperty().not());
        cameraButton.setTooltip(new Tooltip("Camera: read codes and recognise packs"));
        cameraButton.setOnAction(e -> toggleCamera());
        showCameraButton();
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null) {
                closeCamera();                  // leaving Billing gives the camera back
            } else {
                showCameraButton();
            }
        });
    }

    /** The camera button shows only on a counter with a camera chosen in Settings. */
    private void showCameraButton() {
        boolean chosen = CameraSetting.get(services.settings()) != CameraSetting.NONE;
        cameraButton.setVisible(chosen);
        cameraButton.setManaged(chosen);
        if (!chosen) {
            closeCamera();
        }
    }

    private void toggleCamera() {
        if (cameraPanel != null && cameraPanel.getParent() != null) {
            closeCamera();
            return;
        }
        if (cameraPanel == null) {
            cameraPanel = new CameraPanel(services, this::scanFromCamera, this::addSuggested, this::closeCamera);
        }
        VBox left = (VBox) scanBar.getParent();
        left.getChildren().add(left.getChildren().indexOf(scanBar) + 1, cameraPanel);
        cameraButton.getStyleClass().add("camera-on");
        cameraPanel.start(cameras.apply(CameraSetting.get(services.settings())));
        scanField.requestFocus();
    }

    private void closeCamera() {
        if (cameraPanel == null || cameraPanel.getParent() == null) {
            return;
        }
        cameraPanel.stop();
        ((VBox) cameraPanel.getParent()).getChildren().remove(cameraPanel);
        cameraButton.getStyleClass().remove("camera-on");
        scanField.requestFocus();
    }

    /**
     * The codes the camera read on one pack: the pack is added once, like one scan. A pack read while a question
     * about another pack's code is open waits for the answer and is added after it.
     */
    private void scanFromCamera(List<String> codes) {
        if (cameraCodeOpen) {
            if (!CodeDebounce.samePack(codes, cameraPackCodes)) {
                cameraWaiting.add(codes);
            }
            return;
        }
        cameraCodeOpen = true;
        try {
            addCameraPack(codes);
            while (!cameraWaiting.isEmpty()) {
                addCameraPack(cameraWaiting.poll());
            }
        } finally {
            cameraCodeOpen = false;
            cameraPackCodes = List.of();
        }
    }

    /**
     * Adds one pack for its codes: the first code that names a medicine, or else a question about its first code.
     * Codes that are not a medicine's code (a web link in a QR code) are never used or linked from the camera.
     */
    private void addCameraPack(List<String> codes) {
        cameraPackCodes = codes;
        try {
            List<String> packCodes = codes.stream().filter(CodeDebounce::isPackCode).toList();
            if (packCodes.isEmpty()) {
                return;
            }
            String used = null;
            ScanResult usedResult = null;
            String alsoInView = null;
            for (String code : packCodes) {
                ScanResult result = services.scanner().resolve(code);
                Optional<UUID> product = productOf(result);
                if (product.isEmpty()) {
                    continue;
                }
                if (usedResult == null) {
                    used = code;
                    usedResult = result;
                } else if (alsoInView == null && !product.equals(productOf(usedResult))) {
                    alsoInView = services.products().findById(product.get()).map(Product::name).orElse(null);
                }
            }
            if (usedResult == null) {
                used = packCodes.get(0);
                usedResult = services.scanner().resolve(used);
            }
            handleHit(usedResult, used);
            if (alsoInView != null) {
                String added = productOf(usedResult).flatMap(services.products()::findById).map(Product::name)
                        .orElse("one pack");
                String twoInView = "Two medicines were in view, so only " + added + " was added. Take both away, "
                        + "then show " + alsoInView + " on its own.";
                if (cameraPanel != null && cameraPanel.getParent() != null) {
                    cameraPanel.note(twoInView, "error");
                } else {
                    error(twoInView);
                }
            }
        } catch (RuntimeException e) {
            error(e.getMessage());
        }
    }

    private Optional<UUID> productOf(ScanResult result) {
        return switch (result) {
            case ScanResult.BatchHit hit -> services.batches().findById(hit.batchId()).map(Batch::productId);
            case ScanResult.ProductHit hit -> Optional.of(hit.productId());
            case ScanResult.Unknown unknown -> Optional.empty();
        };
    }

    // ---------------------------------------------------------------- phone as camera

    /** The port and the counter's network addresses for the phone's page; tests use any free port. */
    void setPhoneNetwork(int port, Supplier<List<String>> hosts) {
        this.phonePort = port;
        this.phoneHosts = hosts;
    }

    private void setUpPhoneButton() {
        phoneButton.setId("phoneButton");
        phoneButton.setTooltip(new Tooltip("Use a phone as the camera"));
        phoneButton.setOnAction(e -> togglePhone());
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null) {
                stopPhone();                    // leaving Billing stops the phone's page
            }
        });
    }

    private void togglePhone() {
        if (phonePanel != null && phonePanel.getParent() != null) {
            stopPhone();
            return;
        }
        if (phonePanel == null) {
            phonePanel = new PhonePanel(services, this::scanFromPhone, this::addSuggested, this::stopPhone);
        }
        VBox left = (VBox) scanBar.getParent();
        left.getChildren().add(left.getChildren().indexOf(scanBar) + 1, phonePanel);
        phoneButton.getStyleClass().add("camera-on");
        phonePanel.start(phonePort, phoneHosts);
        scanField.requestFocus();
    }

    /** Stops the phone's page and forgets its address; safe to call when it is not running. */
    void stopPhone() {
        if (phonePanel == null) {
            return;
        }
        phonePanel.stop();
        if (phonePanel.getParent() != null) {
            ((VBox) phonePanel.getParent()).getChildren().remove(phonePanel);
        }
        phoneButton.getStyleClass().remove("camera-on");
    }

    /** One photo from the phone is one pack, billed like a webcam read; says on the phone what happened. */
    private String scanFromPhone(List<String> codes) {
        java.util.Map<String, Integer> before = unitsByItem();
        scanFromCamera(codes);
        java.util.Map<String, Integer> after = unitsByItem();
        for (var e : after.entrySet()) {
            if (e.getValue() > before.getOrDefault(e.getKey(), 0)) {
                return "Added " + e.getKey();
            }
        }
        return "Nothing added. See the counter.";
    }

    private java.util.Map<String, Integer> unitsByItem() {
        java.util.Map<String, Integer> units = new java.util.LinkedHashMap<>();
        for (BillLine line : draft.lines()) {
            units.merge(line.productName(), line.units(), Integer::sum);
        }
        return units;
    }

    /** A pack the pharmacist picked from the camera's suggestions: one pack, earliest expiry first. */
    private void addSuggested(Product p) {
        change(() -> draft.addProduct(p, p.packSize()));
    }

    // ---------------------------------------------------------------- small builders

    private static boolean isInside(Node node, Node parent) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n == parent) {
                return true;
            }
        }
        return false;
    }

    private static Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        return l;
    }

    private static Label key(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("key");
        return l;
    }

    private static VBox labelled(String text, TextField field) {
        Label label = new Label(text);
        label.getStyleClass().addAll("muted", "field-label");
        label.setLabelFor(field);
        return new VBox(2, label, field);
    }

    private static Button iconButton(Feather icon, String accessible) {
        Button b = new Button();
        b.setGraphic(Icons.of(icon));
        b.setAccessibleText(accessible);
        b.getStyleClass().add("icon-button");
        return b;
    }

    /** A button whose face shows an icon, its text and the key that also presses it. */
    private static Button keyedButton(String text, Feather icon, String keyName) {
        Button b = new Button(text);
        HBox face = new HBox(8);
        face.setAlignment(Pos.CENTER);
        if (icon != null) {
            face.getChildren().add(Icons.of(icon));
        }
        Label label = new Label(text);
        label.getStyleClass().add("button-text");
        face.getChildren().add(label);
        if (keyName != null) {
            face.getChildren().add(key(keyName));
            b.setAccessibleText(text + ", " + keyName);
        }
        b.setGraphic(face);
        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        return b;
    }

    private final class SuggestionCell extends ListCell<Product> {
        SuggestionCell() {
            setOnMouseClicked(e -> {
                Product p = getItem();
                if (p != null && !isEmpty()) {
                    addProduct(p, qtyField.getText());
                    e.consume();
                }
            });
        }

        @Override
        protected void updateItem(Product p, boolean empty) {
            super.updateItem(p, empty);
            setText(null);
            if (empty || p == null) {
                setGraphic(null);
                return;
            }
            LocalDate today = LocalDate.now(services.clock());
            Label name = new Label(p.name());
            name.getStyleClass().add("item-name");
            Label detail = new Label(describe(p.genericName(), p.packSize()));
            detail.getStyleClass().add("muted");
            VBox text = new VBox(2, name, detail);
            HBox.setHgrow(text, Priority.ALWAYS);

            List<Batch> sellable = services.batches().findByProduct(p.id()).stream()
                    .filter(b -> !Expiry.isExpired(b.expiry(), today) && b.unitsInStock() > 0)
                    .sorted(Comparator.comparing(Batch::expiry))
                    .toList();
            VBox right = new VBox(2);
            right.setAlignment(Pos.CENTER_RIGHT);
            if (!sellable.isEmpty()) {
                MoneyLabel mrp = new MoneyLabel();
                mrp.setAmount(sellable.get(0).mrp());
                right.getChildren().add(mrp);
            }
            int units = services.batches().sellableUnits(p.id(), today);
            Label stock;
            if (units <= 0) {
                stock = new Label("Out of stock");
                stock.getStyleClass().add("rx-tag");
            } else if (units % p.packSize() == 0) {
                stock = new Label(units / p.packSize() + (units == p.packSize() ? " pack" : " packs") + " in stock");
                stock.getStyleClass().add("muted");
            } else {
                stock = new Label(units + " " + p.unit() + " in stock");
                stock.getStyleClass().add("muted");
            }
            right.getChildren().add(stock);
            HBox row = new HBox(12, text, right);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
        }
    }
}
