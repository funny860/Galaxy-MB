package com.medbilling.core.stockin;

import java.util.List;

/** The rows that read cleanly and the problems found. */
public record ParsedInvoice(List<InvoiceRow> rows, List<RowError> errors) {
    public ParsedInvoice {
        rows = List.copyOf(rows);
        errors = List.copyOf(errors);
    }

    static ParsedInvoice error(String message) {
        return new ParsedInvoice(List.of(), List.of(new RowError(0, message)));
    }
}
