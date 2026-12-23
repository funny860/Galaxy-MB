package com.medbilling.core.sync;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.catalog.Names;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.stock.StockCorrection;
import com.medbilling.core.stock.StockCorrectionService;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRepository;
import com.medbilling.core.staff.StaffRole;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Applies a change made on another counter, once. It writes with its own SQL, so nothing it applies is logged again
 * as a new change; the change itself goes into this counter's log under its own id and counter.
 */
public final class ChangeApplier {
    /**
     * Which of two changes to the same thing is later: by time, then counter. One counter's changes arrive in the
     * order it made them, so of two with the same time and counter, the one arriving now is the later.
     */
    private static final Comparator<Change> LATER = Comparator.comparing(Change::createdAt)
            .thenComparingInt(Change::counter);

    private final Database db;
    private final ProductSearch search;
    private final List<Consumer<Set<String>>> listeners = new CopyOnWriteArrayList<>();

    public ChangeApplier(Database db, ProductSearch search) {
        this.db = db;
        this.search = search;
    }

    /**
     * Runs after changes from another counter are applied here, with the kinds of the new ones, once a round:
     * for example {@code staff}, so the counter asks who is there again. Runs on the thread that applied them.
     */
    public void onApplied(Consumer<Set<String>> listener) {
        listeners.add(listener);
    }

    /** Applies the change; false, and nothing changes, when its id is already in the log. */
    public boolean apply(Change change) {
        return applyAll(List.of(change)) == 1;
    }

    /**
     * Applies one round of changes in order and returns how many were new; then tells the listeners, once, also
     * when a change fails part way: those before it are in, and are not new when the round comes again.
     */
    public int applyAll(List<Change> changes) {
        Set<String> kinds = new TreeSet<>();
        int applied = 0;
        try {
            for (Change change : changes) {
                if (applyOne(change)) {
                    kinds.add(change.kind());
                    applied++;
                }
            }
        } finally {
            if (!kinds.isEmpty()) {
                Set<String> told = Set.copyOf(kinds);
                listeners.forEach(l -> l.accept(told));
            }
        }
        return applied;
    }

    private boolean applyOne(Change change) {
        Optional<Product> forSearch = db.inTransaction(c -> {
            if (!logged(c, change)) {
                return null;
            }
            String at = Timestamps.format(change.createdAt());
            switch (change.kind()) {
                case "product" -> {
                    if (isLatest(c, change)) {
                        Product p = Json.gson().fromJson(change.body(), Product.class);
                        upsertProduct(c, p, at);
                        return Optional.of(p);
                    }
                }
                case "barcode" -> {
                    if (isLatestOf(c, change, "barcode", "barcode-unlink")) {
                        JsonObject b = object(change);
                        update(c, "INSERT INTO barcodes (code, product_id) VALUES (?, ?) "
                                + "ON CONFLICT (code) DO UPDATE SET product_id = excluded.product_id",
                                text(b, "code"), text(b, "productId"));
                    }
                }
                case "barcode-unlink" -> {
                    if (isLatestOf(c, change, "barcode", "barcode-unlink")) {
                        update(c, "DELETE FROM barcodes WHERE code = ?", text(object(change), "code"));
                    }
                }
                case "stock-correction" -> {
                    StockCorrection sc = Json.gson().fromJson(change.body(), StockCorrection.class);
                    StockCorrectionService.insert(c, sc);
                    moveStock(c, sc.batchId().toString(), sc.delta(), at);
                }
                case "customer" -> {
                    if (isLatest(c, change)) {
                        JsonObject b = object(change);
                        update(c, "INSERT INTO customers (phone, name, updated_at) VALUES (?, ?, ?) ON CONFLICT "
                                + "(phone) DO UPDATE SET name = excluded.name, updated_at = excluded.updated_at",
                                text(b, "phone"), text(b, "name"), at);
                    }
                }
                case "setting" -> {
                    JsonObject b = object(change);
                    String key = text(b, "key");
                    if (SettingsRepository.isShopWide(key) && isLatest(c, change)) {
                        update(c, "INSERT INTO settings (key, value) VALUES (?, ?) "
                                + "ON CONFLICT (key) DO UPDATE SET value = excluded.value", key, text(b, "value"));
                    }
                }
                case "purchase" -> applyPurchase(c, Json.gson().fromJson(change.body(), PurchaseChange.class), at);
                case "bill" -> {
                    Bill bill = Json.gson().fromJson(change.body(), Bill.class);
                    BillService.insert(c, bill);
                    for (BillLine line : bill.lines()) {
                        moveStock(c, line.batchId().toString(), -line.units(), at);
                    }
                }
                case "cancel" -> {
                    JsonObject b = object(change);
                    String billId = text(b, "billId");
                    if (update(c, "UPDATE bills SET cancelled = 1, cancelled_at = ? WHERE id = ? AND cancelled = 0",
                            text(b, "cancelledAt"), billId) == 1) {
                        try (PreparedStatement s = c.prepareStatement(
                                "SELECT batch_id, units FROM bill_lines WHERE bill_id = ?")) {
                            s.setString(1, billId);
                            try (ResultSet rs = s.executeQuery()) {
                                while (rs.next()) {
                                    moveStock(c, rs.getString(1), rs.getInt(2), at);
                                }
                            }
                        }
                    }
                }
                case "pack-photo" -> {
                    JsonObject b = object(change);
                    update(c, "INSERT OR IGNORE INTO pack_photos (id, product_id, jpeg, created_at) "
                            + "VALUES (?, ?, ?, ?)", text(b, "id"), text(b, "productId"),
                            Base64.getDecoder().decode(text(b, "jpeg")), at);
                }
                case "staff" -> {
                    if (isLatest(c, change)) {
                        JsonObject b = object(change);
                        StaffRepository.upsert(c, new Staff(UUID.fromString(text(b, "id")), text(b, "name"),
                                StaffRole.valueOf(text(b, "role")), text(b, "pinHash")),
                                Boolean.parseBoolean(text(b, "removed")), at);
                    }
                }
                default -> throw new IllegalArgumentException("Unknown change kind " + change.kind());
            }
            return Optional.<Product>empty();
        });
        if (forSearch == null) {
            return false;
        }
        forSearch.ifPresent(search::upsert);
        return true;
    }

    /** Puts the change in this counter's log; false when it is there already. */
    private static boolean logged(Connection c, Change change) throws SQLException {
        return update(c, "INSERT OR IGNORE INTO changes (id, counter, kind, entity, body, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)", change.id().toString(), change.counter(), change.kind(),
                change.entity(), change.body(), Timestamps.format(change.createdAt())) == 1;
    }

    /** Whether no other logged change to the same thing is later than this one. */
    private static boolean isLatest(Connection c, Change change) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT seq, id, counter, kind, entity, body, created_at "
                + "FROM changes WHERE kind = ? AND entity = ? AND id <> ? "
                + "ORDER BY created_at DESC, counter DESC, id DESC LIMIT 1")) {
            s.setString(1, change.kind());
            s.setString(2, change.entity());
            s.setString(3, change.id().toString());
            try (ResultSet rs = s.executeQuery()) {
                return !rs.next() || LATER.compare(change, ChangeLog.read(rs)) >= 0;
            }
        }
    }

    /** Whether no other logged change of these kinds to the same thing is later: a link and an unlink of a code. */
    private static boolean isLatestOf(Connection c, Change change, String kind, String otherKind)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT seq, id, counter, kind, entity, body, created_at "
                + "FROM changes WHERE kind IN (?, ?) AND entity = ? AND id <> ? "
                + "ORDER BY created_at DESC, counter DESC, id DESC LIMIT 1")) {
            s.setString(1, kind);
            s.setString(2, otherKind);
            s.setString(3, change.entity());
            s.setString(4, change.id().toString());
            try (ResultSet rs = s.executeQuery()) {
                return !rs.next() || LATER.compare(change, ChangeLog.read(rs)) >= 0;
            }
        }
    }

    private static void upsertProduct(Connection c, Product p, String at) throws SQLException {
        update(c, """
                INSERT INTO products (id, name, name_key, generic_name, manufacturer, hsn, gst_bp, pack_size,
                  unit, schedule, default_discount_bp, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET name = excluded.name, name_key = excluded.name_key,
                  generic_name = excluded.generic_name, manufacturer = excluded.manufacturer, hsn = excluded.hsn,
                  gst_bp = excluded.gst_bp, pack_size = excluded.pack_size, unit = excluded.unit,
                  schedule = excluded.schedule, default_discount_bp = excluded.default_discount_bp,
                  updated_at = excluded.updated_at""", p.id().toString(), p.name(), Names.normalize(p.name()),
                p.genericName(), p.manufacturer(), p.hsn(), p.gstBasisPoints(), p.packSize(), p.unit(),
                p.schedule().name(), p.defaultDiscountBasisPoints(), at);
    }

    private static void applyPurchase(Connection c, PurchaseChange p, String at) throws SQLException {
        update(c, "INSERT OR IGNORE INTO purchases (id, distributor, distributor_key, invoice_no, invoice_date, "
                + "imported_at) VALUES (?, ?, ?, ?, ?, ?)", p.id().toString(), p.distributor(),
                Names.normalize(p.distributor()), p.invoiceNo(), p.invoiceDate().toString(),
                Timestamps.format(p.importedAt()));
        for (PurchaseChange.BatchIn b : p.batches()) {
            update(c, "INSERT OR IGNORE INTO batches (id, short_code, product_id, batch_no, expiry, mrp_paise, "
                    + "purchase_rate_paise, units_in_stock, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)",
                    b.id().toString(), b.shortCode(), b.productId().toString(), b.batchNo(), b.expiry().toString(),
                    b.mrp().paise(), b.purchaseRate().paise(), at);
        }
        for (PurchaseChange.Line line : p.lines()) {
            moveStock(c, line.batchId().toString(), line.units(), at);
            update(c, "INSERT INTO purchase_lines (purchase_id, row_no, batch_id, packs, free_packs, rate_paise) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", p.id().toString(), line.rowNo(), line.batchId().toString(),
                    line.packs(), line.freePacks(), line.rate().paise());
        }
    }

    /** Adds (or with a negative number takes) units; stock may go below zero only here. */
    private static void moveStock(Connection c, String batchId, int units, String at) throws SQLException {
        update(c, "UPDATE batches SET units_in_stock = units_in_stock + ?, updated_at = ? WHERE id = ?",
                units, at, batchId);
    }

    private static int update(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                s.setObject(i + 1, params[i]);
            }
            return s.executeUpdate();
        }
    }

    private static JsonObject object(Change change) {
        return JsonParser.parseString(change.body()).getAsJsonObject();
    }

    private static String text(JsonObject o, String name) {
        return o.get(name).getAsString();
    }
}
