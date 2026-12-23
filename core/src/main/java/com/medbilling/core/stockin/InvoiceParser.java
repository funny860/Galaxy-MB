package com.medbilling.core.stockin;

import com.medbilling.core.catalog.Names;
import com.medbilling.core.money.Money;
import com.medbilling.core.money.Percent;
import com.medbilling.core.stock.Expiry;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/** Finds the header row in a distributor's invoice and reads every item row after it. */
public final class InvoiceParser {
    static final String NO_HEADER =
            "Could not find the header row. Needed columns: Item name, Batch, Expiry, Qty, MRP, GST %";

    private enum Column { NAME, MANUFACTURER, PACK, BATCH, EXPIRY, QTY, FREE, MRP, RATE, HSN, GST, CGST, SGST }

    private static final Map<Column, Set<String>> ALIASES = new EnumMap<>(Map.ofEntries(
            Map.entry(Column.NAME, Set.of("itemname", "item", "product", "productname", "description",
                    "itemdescription", "particulars")),
            Map.entry(Column.MANUFACTURER, Set.of("mfr", "mfg", "mfgr", "company", "manufacturer")),
            Map.entry(Column.PACK, Set.of("pack", "packing", "packsize", "pkg")),
            Map.entry(Column.BATCH, Set.of("batch", "batchno", "batchnumber", "bno")),
            Map.entry(Column.EXPIRY, Set.of("exp", "expiry", "expdate", "expirydate")),
            Map.entry(Column.QTY, Set.of("qty", "quantity", "billedqty")),
            Map.entry(Column.FREE, Set.of("free", "freeqty", "fqty", "sch", "scheme")),
            Map.entry(Column.MRP, Set.of("mrp")),
            Map.entry(Column.RATE, Set.of("rate", "ptr", "purchaserate", "prate")),
            Map.entry(Column.HSN, Set.of("hsn", "hsncode", "hsnsac")),
            Map.entry(Column.GST, Set.of("gst", "gstpercent", "gstrate", "tax", "taxpercent", "igst", "igstpercent")),
            Map.entry(Column.CGST, Set.of("cgst", "cgstpercent")),
            Map.entry(Column.SGST, Set.of("sgst", "sgstpercent"))));

    private InvoiceParser() {
    }

    /** Reads a CSV file; each record becomes one row, so row numbers match the file's lines. */
    public static ParsedInvoice parseCsv(Reader csv) {
        List<List<String>> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.builder().setFormat(CSVFormat.DEFAULT).setReader(csv).get()) {
            for (CSVRecord record : parser) {
                rows.add(record.toList());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return parse(rows);
    }

    /** Reads rows of cell text; list index i is file row i + 1. */
    public static ParsedInvoice parse(List<List<String>> rows) {
        int limit = Math.min(30, rows.size());
        for (int i = 0; i < limit; i++) {
            Map<Column, Integer> columns = header(rows.get(i));
            if (columns != null) {
                return readRows(rows, i, columns);
            }
        }
        return ParsedInvoice.error(NO_HEADER);
    }

    private static Map<Column, Integer> header(List<String> cells) {
        Map<Column, Integer> found = new EnumMap<>(Column.class);
        for (int c = 0; c < cells.size(); c++) {
            String key = Names.normalize(clean(cells.get(c))).replace(" ", "");
            for (Map.Entry<Column, Set<String>> alias : ALIASES.entrySet()) {
                if (alias.getValue().contains(key) && !found.containsKey(alias.getKey())) {
                    found.put(alias.getKey(), c);
                }
            }
        }
        boolean gst = found.containsKey(Column.GST)
                || (found.containsKey(Column.CGST) && found.containsKey(Column.SGST));
        boolean needed = found.containsKey(Column.NAME) && found.containsKey(Column.BATCH)
                && found.containsKey(Column.EXPIRY) && found.containsKey(Column.QTY) && found.containsKey(Column.MRP);
        return gst && needed ? found : null;
    }

    private static ParsedInvoice readRows(List<List<String>> rows, int headerIndex, Map<Column, Integer> columns) {
        List<InvoiceRow> good = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        for (int i = headerIndex + 1; i < rows.size(); i++) {
            List<String> cells = rows.get(i);
            String name = cell(cells, columns, Column.NAME);
            String batch = cell(cells, columns, Column.BATCH);
            String expiry = cell(cells, columns, Column.EXPIRY);
            if (name.isEmpty() || (batch.isEmpty() && expiry.isEmpty())) {
                continue;
            }
            int rowNumber = i + 1;
            try {
                good.add(readRow(rowNumber, cells, columns));
            } catch (IllegalArgumentException e) {
                errors.add(new RowError(rowNumber, e.getMessage()));
            }
        }
        return new ParsedInvoice(good, errors);
    }

    private static InvoiceRow readRow(int rowNumber, List<String> cells, Map<Column, Integer> columns) {
        String name = cell(cells, columns, Column.NAME);
        String batch = cell(cells, columns, Column.BATCH);
        if (batch.isEmpty()) {
            throw new IllegalArgumentException("batch number is missing");
        }
        PackInfo pack = PackParser.parse(cell(cells, columns, Column.PACK), name);
        YearMonth expiry = Expiry.parse(cell(cells, columns, Column.EXPIRY));

        String qty = cell(cells, columns, Column.QTY).replace(",", "").replace(" ", "");
        int packs;
        int free;
        if (qty.matches("\\d+\\+\\d+")) {
            packs = Integer.parseInt(qty.substring(0, qty.indexOf('+')));
            free = Integer.parseInt(qty.substring(qty.indexOf('+') + 1));
        } else if (qty.matches("\\d+(\\.0+)?")) {
            packs = Integer.parseInt(qty.replaceAll("\\.0+$", ""));
            free = whole(cell(cells, columns, Column.FREE), "quantity");
        } else {
            throw new IllegalArgumentException("quantity '" + cell(cells, columns, Column.QTY) + "' not understood");
        }
        if (packs + free <= 0) {
            throw new IllegalArgumentException("quantity must be more than 0");
        }

        Money mrp = money(cell(cells, columns, Column.MRP), "MRP");
        if (mrp.paise() <= 0) {
            throw new IllegalArgumentException("MRP must be more than 0");
        }
        String rateText = cell(cells, columns, Column.RATE);
        Money rate = rateText.isEmpty() ? Money.ZERO : money(toPaise(rateText), "rate");

        int gst;
        if (columns.containsKey(Column.GST)) {
            gst = percent(cell(cells, columns, Column.GST));
        } else {
            gst = percent(cell(cells, columns, Column.CGST)) + percent(cell(cells, columns, Column.SGST));
        }
        if (gst < 0 || gst > 4000) {
            throw new IllegalArgumentException("GST " + Percent.format(gst) + "% must be between 0% and 40%");
        }
        return new InvoiceRow(rowNumber, name, cell(cells, columns, Column.MANUFACTURER), pack.packSize(),
                pack.unit(), batch, expiry, packs, free, mrp, rate, cell(cells, columns, Column.HSN), gst);
    }

    private static int whole(String text, String what) {
        String t = text.replace(",", "").replace(" ", "");
        if (t.isEmpty()) {
            return 0;
        }
        if (!t.matches("\\d+(\\.0+)?")) {
            throw new IllegalArgumentException(what + " '" + text + "' not understood");
        }
        return Integer.parseInt(t.replaceAll("\\.0+$", ""));
    }

    /** A rate like {@code 21.4286} rounded half up to paise; anything else is left for {@link #money} to judge. */
    private static String toPaise(String text) {
        String t = text.replace(",", "").replace(" ", "");
        if (!t.matches("\\d+\\.\\d{3,}")) {
            return text;
        }
        return new BigDecimal(t).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static Money money(String text, String what) {
        try {
            return Money.parseRupees(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(what + " '" + text + "' not understood");
        }
    }

    private static int percent(String text) {
        String t = text.replace("%", "").replace(" ", "");
        if (!t.matches("\\d{1,3}(\\.\\d{1,2})?")) {
            throw new IllegalArgumentException("GST '" + text + "' not understood");
        }
        int dot = t.indexOf('.');
        int whole = Integer.parseInt(dot < 0 ? t : t.substring(0, dot));
        int fraction = 0;
        if (dot >= 0) {
            String f = t.substring(dot + 1);
            fraction = Integer.parseInt(f.length() == 1 ? f + "0" : f);
        }
        return whole * 100 + fraction;
    }

    private static String cell(List<String> cells, Map<Column, Integer> columns, Column column) {
        Integer index = columns.get(column);
        if (index == null || index >= cells.size()) {
            return "";
        }
        return clean(cells.get(index));
    }

    private static String clean(String text) {
        return text == null ? "" : text.replace("\uFEFF", "").strip();
    }
}
