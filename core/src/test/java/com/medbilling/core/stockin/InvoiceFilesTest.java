package com.medbilling.core.stockin;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.money.Money;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InvoiceFilesTest {
    @TempDir
    Path dir;

    @Test
    void excelFileWithRealDatesAndASummarySheetParses() throws Exception {   // Review Focus 4
        ParsedInvoice p = InvoiceFiles.read(write(sameWorkbook(new XSSFWorkbook()), "inv.xlsx"));
        assertThat(p.errors()).isEmpty();
        assertThat(p.rows()).containsExactly(new InvoiceRow(5, "DOLO 650 TAB", "", 10, "TAB", "DL1",
                YearMonth.of(2027, 8), 10, 2, Money.ofPaise(3020), Money.ofPaise(2150), "", 500));
    }

    @Test
    void oldExcelFilesReadTheSame() throws Exception {
        assertThat(InvoiceFiles.read(write(sameWorkbook(new HSSFWorkbook()), "inv.xls")).rows())
                .isEqualTo(InvoiceFiles.read(write(sameWorkbook(new XSSFWorkbook()), "inv2.xlsx")).rows())
                .hasSize(1);
    }

    @Test
    void csvStillReadsWhateverTheCaseOfItsName() throws Exception {
        assertThat(InvoiceFiles.read(Files.writeString(dir.resolve("INV.CSV"), InvoiceParserTest.MESSY_CSV)).rows())
                .hasSize(3);
    }

    @Test
    void otherFilesAndBrokenExcelAreRefused() throws Exception {
        assertThat(InvoiceFiles.read(Files.writeString(dir.resolve("photo.jpg"), "x")).errors())
                .extracting(RowError::display).containsExactly("Choose a CSV or Excel file (.csv, .xlsx or .xls)");
        assertThat(InvoiceFiles.read(Files.writeString(dir.resolve("bad.xlsx"), "not excel")).errors())
                .extracting(RowError::display).containsExactly("This file could not be read as an Excel file");
    }

    @Test
    void csvSavedByExcelOnWindowsReads() throws Exception {   // ANSI (windows-1252), not UTF-8
        String csv = "Item Name,Batch,Exp,Qty,MRP,GST %\nDOLO 650 \u2013 TAB,DL1,08/27,10,30.20,5\n";
        Path file = Files.write(dir.resolve("ansi.csv"), csv.getBytes(java.nio.charset.Charset.forName("windows-1252")));
        ParsedInvoice p = InvoiceFiles.read(file);
        assertThat(p.errors()).isEmpty();
        assertThat(p.rows()).extracting(InvoiceRow::name).containsExactly("DOLO 650 \u2013 TAB");
    }

    @Test
    void brokenCsvSaysSoInsteadOfFailingQuietly() throws Exception {
        Path file = Files.writeString(dir.resolve("broken.csv"),
                "Item Name,Batch,Exp,Qty,MRP,GST %\n\"DOLO 650 TAB,DL1,08/27,10,30.20,5\n");
        assertThat(InvoiceFiles.read(file).errors()).extracting(RowError::display)
                .containsExactly("This file could not be read as a CSV file");
    }

    /** A Summary sheet in front, then the items with expiry as a real date, GST as %, rate by formula. */
    private static Workbook sameWorkbook(Workbook wb) {
        row(wb.createSheet("Summary"), 0, "Invoice total 1,234.00");
        Sheet items = wb.createSheet("Items");
        row(items, 0, "ABC Pharma Distributors");
        row(items, 3, "Item Name", "Pack", "Batch No", "Exp", "Qty", "MRP", "PTR", "GST %");
        Row r = row(items, 4, "DOLO 650 TAB", "1x10", "DL1");
        dateCell(r, 3, LocalDate.of(2027, 8, 31), "mmm-yy");   // shows Aug-27
        r.createCell(4).setCellValue("10+2");
        numberCell(r, 5, 30.2, "0.00");
        r.createCell(6).setCellFormula("20+1.5");
        numberCell(r, 7, 0.05, "0%");                          // shows 5%
        return wb;
    }

    private static Row row(Sheet sheet, int index, String... cells) {
        Row r = sheet.createRow(index);
        for (int i = 0; i < cells.length; i++) {
            r.createCell(i).setCellValue(cells[i]);
        }
        return r;
    }

    private static void dateCell(Row row, int col, LocalDate date, String format) {
        var cell = row.createCell(col);
        cell.setCellValue(date);
        cell.setCellStyle(style(row.getSheet().getWorkbook(), format));
    }

    private static void numberCell(Row row, int col, double value, String format) {
        var cell = row.createCell(col);
        cell.setCellValue(value);
        cell.setCellStyle(style(row.getSheet().getWorkbook(), format));
    }

    private static CellStyle style(Workbook wb, String format) {
        CellStyle style = wb.createCellStyle();
        style.setDataFormat(wb.createDataFormat().getFormat(format));
        return style;
    }

    private Path write(Workbook wb, String name) throws IOException {
        Path file = dir.resolve(name);
        try (OutputStream out = Files.newOutputStream(file); wb) {
            wb.write(out);
        }
        return file;
    }
}
