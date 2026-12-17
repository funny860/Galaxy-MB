package com.medbilling.core.stockin;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/** Reads a distributor's invoice file: CSV, or Excel (.xlsx and the older .xls). */
public final class InvoiceFiles {
    static final String WRONG_KIND = "Choose a CSV or Excel file (.csv, .xlsx or .xls)";
    static final String NOT_EXCEL = "This file could not be read as an Excel file";
    static final String NOT_CSV = "This file could not be read as a CSV file";
    static final String PASSWORD = "This Excel file has a password. Save a copy without the password and try again.";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private InvoiceFiles() {
    }

    public static ParsedInvoice read(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".csv")) {
            String text;
            try {
                text = decode(Files.readAllBytes(file));
            } catch (IOException e) {
                return ParsedInvoice.error("This file could not be read: " + e.getMessage());
            }
            try {
                return InvoiceParser.parseCsv(new StringReader(text));
            } catch (RuntimeException e) {   // e.g. a quote that never closes
                return ParsedInvoice.error(NOT_CSV);
            }
        }
        if (name.endsWith(".xlsx") || name.endsWith(".xls")) {
            return readExcel(file);
        }
        return ParsedInvoice.error(WRONG_KIND);
    }

    /** UTF-8 when the bytes are UTF-8; otherwise Windows' own encoding, which Excel uses to save CSV files. */
    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    private static ParsedInvoice readExcel(Path file) {
        quietPoiLogging();
        try (Workbook wb = WorkbookFactory.create(file.toFile(), null, true)) {
            FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
            DataFormatter formatter = new DataFormatter(Locale.US);
            ParsedInvoice first = null;
            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                if (wb.isSheetHidden(i) || wb.isSheetVeryHidden(i)) {
                    continue;
                }
                ParsedInvoice parsed = InvoiceParser.parse(rows(wb.getSheetAt(i), formatter, evaluator));
                if (!isNoHeader(parsed)) {
                    return parsed;
                }
                if (first == null) {
                    first = parsed;
                }
            }
            return first != null ? first : ParsedInvoice.error(InvoiceParser.NO_HEADER);
        } catch (EncryptedDocumentException e) {
            return ParsedInvoice.error(PASSWORD);
        } catch (Exception e) {
            return ParsedInvoice.error(NOT_EXCEL);
        }
    }

    private static List<List<String>> rows(Sheet sheet, DataFormatter formatter, FormulaEvaluator evaluator) {
        List<List<String>> rows = new ArrayList<>();
        for (int r = 0; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            List<String> cells = new ArrayList<>();
            if (row != null) {
                for (int c = 0; c < row.getLastCellNum(); c++) {
                    cells.add(text(row.getCell(c), formatter, evaluator));
                }
            }
            rows.add(cells);
        }
        return rows;
    }

    private static String text(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? evaluator.evaluateFormulaCell(cell) : cell.getCellType();
        if (type == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return DAY.format(cell.getLocalDateTimeCellValue());
        }
        return formatter.formatCellValue(cell, evaluator);
    }

    private static boolean isNoHeader(ParsedInvoice parsed) {
        return parsed.rows().isEmpty() && parsed.errors().size() == 1
                && parsed.errors().get(0).message().equals(InvoiceParser.NO_HEADER);
    }

    private static void quietPoiLogging() {
        if (System.getProperty("log4j2.loggerContextFactory") == null) {
            System.setProperty("log4j2.loggerContextFactory",
                    "org.apache.logging.log4j.simple.SimpleLoggerContextFactory");
        }
    }
}
