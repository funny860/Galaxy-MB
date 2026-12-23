package com.medbilling.core.stockin;

import com.medbilling.core.catalog.Names;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.sync.ChangeLog;
import com.medbilling.core.sync.PurchaseChange;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Turns a distributor's invoice into stock: preview first, then one all-or-nothing import. */
public final class StockInService {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final Database db;
    private final ProductRepository products;
    private final BatchRepository batches;
    private final ProductSearch search;
    private final Clock clock;

    public StockInService(Database db, ProductRepository products, BatchRepository batches, ProductSearch search,
            Clock clock) {
        this.db = db;
        this.products = products;
        this.batches = batches;
        this.search = search;
        this.clock = clock;
    }

    public StockInPreview preview(String distributor, String invoiceNo, LocalDate invoiceDate, ParsedInvoice parsed) {
        String dist = distributor == null ? "" : distributor.strip();
        String inv = invoiceNo == null ? "" : invoiceNo.strip().toUpperCase(Locale.ROOT);
        List<RowError> errors = new ArrayList<>();
        if (dist.isEmpty()) {
            errors.add(new RowError(0, "Enter the distributor name"));
        }
        if (inv.isEmpty()) {
            errors.add(new RowError(0, "Enter the invoice number"));
        }
        if (!dist.isEmpty() && !inv.isEmpty()) {
            alreadyImported(dist, inv).ifPresent(m -> errors.add(new RowError(0, m)));
        }
        errors.addAll(parsed.errors());
        if (parsed.rows().isEmpty() && parsed.errors().isEmpty()) {
            errors.add(new RowError(0, "No items found in the file"));
        }

        List<PreviewLine> lines = new ArrayList<>();
        Map<String, Product> newByKey = new HashMap<>();
        Map<UUID, Product> stored = new HashMap<>();
        Map<UUID, Product> taxed = new HashMap<>();   // a known item takes the invoice's GST and HSN
        for (InvoiceRow row : parsed.rows()) {
            products.findByNameAndPack(row.name(), row.packSize()).ifPresent(p -> {
                stored.putIfAbsent(p.id(), p);
                taxed.merge(p.id(), p.withTax(row.hsn(), row.gstBasisPoints()),
                        (was, now) -> was.withTax(row.hsn(), row.gstBasisPoints()));
            });
        }
        for (InvoiceRow row : parsed.rows()) {
            Optional<Product> known = products.findByNameAndPack(row.name(), row.packSize());
            if (known.isPresent()) {
                Product p = taxed.get(known.get().id());
                Batch existing = batches.findByProductAndBatchNo(p.id(), row.batchNo()).orElse(null);
                if (existing != null && (!existing.mrp().equals(row.mrp()) || !existing.expiry().equals(row.expiry()))) {
                    errors.add(new RowError(row.rowNumber(), "batch " + row.batchNo() + " is already in stock with MRP "
                            + existing.mrp().toPlainString() + " and Exp " + Expiry.format(existing.expiry())
                            + "; this invoice says MRP " + row.mrp().toPlainString() + " and Exp "
                            + Expiry.format(row.expiry())));
                }
                lines.add(new PreviewLine(row, p, false, existing));
            } else {
                String key = Names.normalize(row.name()) + "|" + row.packSize();
                Product p = newByKey.computeIfAbsent(key, k -> new Product(UUID.randomUUID(), row.name(), "",
                        row.manufacturer(), row.hsn(), row.gstBasisPoints(), row.packSize(), row.unit(), Schedule.NONE, 0));
                lines.add(new PreviewLine(row, p, true, null));
            }
        }
        return new StockInPreview(dist, inv, invoiceDate, lines, errors, stored);
    }

    /**
     * Saves the whole invoice in one transaction, logs it (after any items it adds or edits, so another counter
     * learns an item before its stock) and returns the batches it touched, as they now stand.
     */
    public List<Batch> commit(StockInPreview preview) {
        if (!preview.canImport()) {
            throw new IllegalStateException("Fix the errors before importing");
        }
        List<PreviewLine> lines = preview.lines();
        List<Product> saved = new ArrayList<>();
        List<UUID> touched = db.inTransaction(c -> {
            UUID purchaseId = UUID.randomUUID();
            LocalDateTime now = Timestamps.now(clock);
            try (PreparedStatement s = c.prepareStatement("INSERT INTO purchases (id, distributor, distributor_key, "
                    + "invoice_no, invoice_date, imported_at) VALUES (?, ?, ?, ?, ?, ?)")) {
                s.setString(1, purchaseId.toString());
                s.setString(2, preview.distributor());
                s.setString(3, Names.normalize(preview.distributor()));
                s.setString(4, preview.invoiceNo());
                s.setString(5, preview.invoiceDate().toString());
                s.setString(6, Timestamps.format(now));
                s.executeUpdate();
            }
            saved.addAll(saveItems(preview));
            List<UUID> ids = new ArrayList<>();
            Map<UUID, PurchaseChange.BatchIn> batchesIn = new LinkedHashMap<>();
            List<PurchaseChange.Line> linesIn = new ArrayList<>();
            for (PreviewLine line : lines) {
                InvoiceRow row = line.row();
                UUID productId = line.product().id();
                Batch batch = batches.findByProductAndBatchNo(productId, row.batchNo())
                        .orElseGet(() -> batches.insert(productId, row.batchNo(), row.expiry(), row.mrp(), row.rate(), 0));
                int units = (row.packs() + row.freePacks()) * row.packSize();
                batches.addUnits(batch.id(), units);
                batchesIn.putIfAbsent(batch.id(), new PurchaseChange.BatchIn(batch.id(), batch.shortCode(),
                        batch.productId(), batch.batchNo(), batch.expiry(), batch.mrp(), batch.purchaseRate()));
                linesIn.add(new PurchaseChange.Line(row.rowNumber(), batch.id(), row.packs(), row.freePacks(),
                        row.rate(), units));
                try (PreparedStatement s = c.prepareStatement("INSERT INTO purchase_lines (purchase_id, row_no, "
                        + "batch_id, packs, free_packs, rate_paise) VALUES (?, ?, ?, ?, ?, ?)")) {
                    s.setString(1, purchaseId.toString());
                    s.setInt(2, row.rowNumber());
                    s.setString(3, batch.id().toString());
                    s.setInt(4, row.packs());
                    s.setInt(5, row.freePacks());
                    s.setLong(6, row.rate().paise());
                    s.executeUpdate();
                }
                if (!ids.contains(batch.id())) {
                    ids.add(batch.id());
                }
            }
            ChangeLog.record(c, now, "purchase", purchaseId.toString(), new PurchaseChange(purchaseId,
                    preview.distributor(), preview.invoiceNo(), preview.invoiceDate(), now,
                    List.copyOf(batchesIn.values()), linesIn));
            return ids;
        });
        saved.forEach(search::upsert);
        return touched.stream().map(id -> batches.findById(id).orElseThrow()).toList();
    }

    /**
     * Saves the items the invoice adds or changes and returns them as saved. A new item is saved as the preview
     * shows it. A known item is read again as it stands now, so an edit made since the preview, on this counter or
     * another, stays: the invoice gives it only its GST and HSN, and the discount if one was typed in the preview.
     */
    private List<Product> saveItems(StockInPreview preview) {
        Map<UUID, Product> stored = new HashMap<>();
        Map<UUID, Product> items = new LinkedHashMap<>();
        for (PreviewLine line : preview.lines()) {
            Product p = line.product();
            Product before = preview.storedProducts().get(p.id());
            if (before == null) {
                items.putIfAbsent(p.id(), p);
                continue;
            }
            Product current = stored.computeIfAbsent(p.id(), id -> products.findById(id).orElse(before));
            Product item = items.getOrDefault(p.id(), current).withTax(line.row().hsn(), line.row().gstBasisPoints());
            if (p.defaultDiscountBasisPoints() != before.defaultDiscountBasisPoints()) {
                item = item.withDefaultDiscount(p.defaultDiscountBasisPoints());
            }
            items.put(p.id(), item);
        }
        List<Product> saved = items.values().stream().filter(p -> !p.equals(stored.get(p.id()))).toList();
        saved.forEach(products::save);
        return saved;
    }

    private Optional<String> alreadyImported(String distributor, String invoiceNo) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT distributor, invoice_no, imported_at FROM purchases "
                    + "WHERE distributor_key = ? AND invoice_no = ?")) {
                s.setString(1, Names.normalize(distributor));
                s.setString(2, invoiceNo);
                try (ResultSet rs = s.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.<String>empty();
                    }
                    LocalDateTime at = Timestamps.parse(rs.getString(3));
                    return Optional.of("Invoice " + rs.getString(2) + " from " + rs.getString(1)
                            + " was already imported on " + DAY.format(at));
                }
            }
        });
    }
}
