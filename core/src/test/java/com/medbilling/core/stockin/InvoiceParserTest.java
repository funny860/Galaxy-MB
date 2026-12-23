package com.medbilling.core.stockin;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.money.Money;
import java.io.StringReader;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

public class InvoiceParserTest {
    /** A distributor's CSV as it really arrives; reused by InvoiceFilesTest and ChangeLogTest. */
    public static final String MESSY_CSV = """
            \uFEFFABC Pharma Distributors,,,,,,,,,
            Invoice No: INV-1,,,,,,,,,
            ,,,,,,,,,
            Item Name,Mfr,Pack,Batch No,Exp,Qty,MRP,PTR,HSN,GST %
            DOLO 650 TAB,Micro Labs,1x10,DL1,08/27,10+2,30.20,21.50,30049099,5
            COFREX SYRUP,Acme,100ML,SY1,AUG-27,5,115.00,80.00,30049099,18
            CEFIX 200 TAB,Acme,10'S,CF1,03/2027,3,109.00,75.00,30042019,5
            TOTAL,,,,,,,,,
            """;

    @Test
    void messyDistributorFileParses() {   // Review Focus 4
        ParsedInvoice p = InvoiceParser.parseCsv(new StringReader(MESSY_CSV));
        assertThat(p.errors()).isEmpty();
        assertThat(p.rows()).hasSize(3);
        assertThat(p.rows().get(0)).isEqualTo(new InvoiceRow(5, "DOLO 650 TAB", "Micro Labs", 10, "TAB", "DL1",
                YearMonth.of(2027, 8), 10, 2, Money.ofPaise(3020), Money.ofPaise(2150), "30049099", 500));
        assertThat(p.rows().get(1).rowNumber()).isEqualTo(6);
        assertThat(p.rows().get(1).packSize()).isEqualTo(1);
        assertThat(p.rows().get(1).gstBasisPoints()).isEqualTo(1800);
        assertThat(p.rows().get(2).expiry()).isEqualTo(YearMonth.of(2027, 3));
    }

    @Test
    void badRowsAreReportedWithRowNumbers() {   // CGST% + SGST% columns, no Pack column
        String bad = """
                Item,Batch,Expiry,Qty,MRP,CGST%,SGST%
                DOLO 650 TAB,DL1,13/27,10,30.20,2.5,2.5
                DOLO 650 TAB,DL1,08/27,ten,30.20,2.5,2.5
                DOLO 650 TAB,DL1,08/27,10,30.20,25,25
                DOLO 650 TAB,,08/27,10,30.20,2.5,2.5
                DOLO 650 TAB,DL2,08/27,10,30.20,2.5,2.5
                """;
        ParsedInvoice b = InvoiceParser.parseCsv(new StringReader(bad));
        assertThat(b.errors()).extracting(RowError::display).containsExactly(
                "Row 2: expiry '13/27' not understood",
                "Row 3: quantity 'ten' not understood",
                "Row 4: GST 50% must be between 0% and 40%",
                "Row 5: batch number is missing");
        assertThat(b.rows()).extracting(InvoiceRow::batchNo).containsExactly("DL2");
        assertThat(b.rows().get(0).gstBasisPoints()).isEqualTo(500);
    }

    @Test
    void noHeaderRow() {
        assertThat(InvoiceParser.parseCsv(new StringReader("a,b,c\n1,2,3\n")).errors())
                .extracting(RowError::display).containsExactly(
                        "Could not find the header row. Needed columns: Item name, Batch, Expiry, Qty, MRP, GST %");
    }

    @Test
    void rateWithMoreThanTwoDecimalsRoundsToPaise() {   // rate after scheme, or worked out by a formula
        ParsedInvoice p = InvoiceParser.parseCsv(new StringReader("""
                Item Name,Batch,Exp,Qty,MRP,Rate,GST %
                DOLO 650 TAB,DL1,08/27,10,30.20,21.4286,5
                CEFIX 200 TAB,CF1,03/27,5,109.00,26.96428571,5
                """));
        assertThat(p.errors()).isEmpty();
        assertThat(p.rows()).extracting(InvoiceRow::rate).containsExactly(Money.ofPaise(2143), Money.ofPaise(2696));
    }
}
