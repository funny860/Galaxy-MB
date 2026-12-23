package com.medbilling.core.stockin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * An invoice typed in by hand, one row at a time. The rows are read by {@link InvoiceParser}, exactly as a file's
 * rows are, so the checks and messages are the same; rows are numbered from 1 in the order they were typed.
 */
public final class TypedInvoice {
    private static final List<String> HEADER = List.of("Item name", "Pack", "Batch", "Expiry", "Qty", "Free", "MRP",
            "Rate", "GST %", "HSN");

    /** One row as typed: every field is text, read as the same column of a file would be. */
    public record Row(String name, String pack, String batch, String expiry, String qty, String free, String mrp,
            String rate, String gst, String hsn) {

        List<String> cells() {
            return List.of(text(name), text(pack), text(batch), text(expiry), text(qty), text(free), text(mrp),
                    text(rate), text(gst), text(hsn));
        }

        private static String text(String s) {
            return s == null ? "" : s;
        }
    }

    private final List<Row> rows = new ArrayList<>();

    /** Adds the row if it reads cleanly; otherwise leaves the rows as they are and says what is wrong. */
    public Optional<RowError> add(Row row) {
        int number = rows.size() + 1;
        List<String> cells = row.cells();
        if (cells.get(0).isBlank()) {
            return Optional.of(new RowError(number, "item name is missing"));
        }
        if (cells.get(2).isBlank() && cells.get(3).isBlank()) {
            return Optional.of(new RowError(number, "batch number and expiry are missing"));
        }
        ParsedInvoice one = InvoiceParser.parse(List.of(HEADER, cells));
        if (!one.errors().isEmpty()) {
            return Optional.of(new RowError(number, one.errors().get(0).message()));
        }
        rows.add(row);
        return Optional.empty();
    }

    /** Removes the row with this number (from 1); later rows move up. */
    public void remove(int rowNumber) {
        if (rowNumber >= 1 && rowNumber <= rows.size()) {
            rows.remove(rowNumber - 1);
        }
    }

    public void clear() {
        rows.clear();
    }

    public List<Row> rows() {
        return List.copyOf(rows);
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /** The rows as the parser reads them, numbered from 1. */
    public ParsedInvoice parsed() {
        List<List<String>> table = new ArrayList<>();
        table.add(HEADER);
        rows.forEach(r -> table.add(r.cells()));
        ParsedInvoice parsed = InvoiceParser.parse(table);   // the header is row 1, so typed rows start at 2
        return new ParsedInvoice(parsed.rows().stream().map(TypedInvoice::upOne).toList(),
                parsed.errors().stream().map(e -> new RowError(Math.max(0, e.rowNumber() - 1), e.message())).toList());
    }

    private static InvoiceRow upOne(InvoiceRow r) {
        return new InvoiceRow(r.rowNumber() - 1, r.name(), r.manufacturer(), r.packSize(), r.unit(), r.batchNo(),
                r.expiry(), r.packs(), r.freePacks(), r.mrp(), r.rate(), r.hsn(), r.gstBasisPoints());
    }
}
