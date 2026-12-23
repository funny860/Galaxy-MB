package com.medbilling.core.stockin;

import com.medbilling.core.catalog.Product;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What an invoice would do to stock, checked before anything is saved. */
public final class StockInPreview {
    private final String distributor;
    private final String invoiceNo;
    private final LocalDate invoiceDate;
    private final List<PreviewLine> lines;
    private final List<RowError> errors;
    private final Map<UUID, Product> storedProducts;

    StockInPreview(String distributor, String invoiceNo, LocalDate invoiceDate, List<PreviewLine> lines,
            List<RowError> errors, Map<UUID, Product> storedProducts) {
        this.distributor = distributor;
        this.invoiceNo = invoiceNo;
        this.invoiceDate = invoiceDate;
        this.lines = new ArrayList<>(lines);
        this.errors = List.copyOf(errors);
        this.storedProducts = Map.copyOf(storedProducts);
    }

    public String distributor() {
        return distributor;
    }

    public String invoiceNo() {
        return invoiceNo;
    }

    public LocalDate invoiceDate() {
        return invoiceDate;
    }

    public List<PreviewLine> lines() {
        return List.copyOf(lines);
    }

    public List<RowError> errors() {
        return errors;
    }

    public boolean canImport() {
        return errors.isEmpty() && !lines.isEmpty();
    }

    /**
     * Puts the edited item on every line that holds it. A known item may change only its discount here; its GST
     * and HSN come from the invoice.
     */
    public void replaceProduct(Product edited) {
        Product current = lines.stream().map(PreviewLine::product).filter(p -> p.id().equals(edited.id()))
                .findFirst().orElse(null);
        if (storedProducts.containsKey(edited.id()) && current != null
                && !current.withDefaultDiscount(edited.defaultDiscountBasisPoints()).equals(edited)) {
            throw new IllegalArgumentException("Only the discount can be changed for an existing item");
        }
        for (int i = 0; i < lines.size(); i++) {
            PreviewLine line = lines.get(i);
            if (line.product().id().equals(edited.id())) {
                lines.set(i, new PreviewLine(line.row(), edited, line.newProduct(), line.existingBatch()));
            }
        }
    }

    /** Items as stored before this invoice, by id; new items are absent. */
    Map<UUID, Product> storedProducts() {
        return storedProducts;
    }
}
