package com.medbilling.core.register;

import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.stock.Quantity;
import java.io.IOException;
import java.io.Writer;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/** The Schedule H1 and X register, read from saved bills. */
public final class ScheduleRegister {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final String[] HEADER = {"Date", "Bill No", "Drug", "Batch", "Quantity", "Schedule", "Patient",
        "Patient Address", "Doctor", "Doctor Address"};

    private final Database db;

    public ScheduleRegister(Database db) {
        this.db = db;
    }

    /** H1 and X lines of bills not cancelled, from {@code from} to {@code to} inclusive, by bill number then line. */
    public List<RegisterEntry> entries(LocalDate from, LocalDate to) {
        return db.query(c -> {
            List<RegisterEntry> entries = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("""
                    SELECT b.created_at, b.bill_no, l.product_name, l.batch_no, l.units, l.pack_size, l.unit,
                      l.schedule, b.patient_name, b.patient_address, b.doctor_name, b.doctor_address
                    FROM bill_lines l JOIN bills b ON b.id = l.bill_id
                    WHERE b.cancelled = 0 AND l.schedule IN ('H1', 'X') AND b.created_at >= ? AND b.created_at < ?
                    ORDER BY b.bill_no, l.line_no""")) {
                s.setString(1, Timestamps.format(from.atStartOfDay()));
                s.setString(2, Timestamps.format(to.plusDays(1).atStartOfDay()));
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        entries.add(new RegisterEntry(Timestamps.parse(rs.getString("created_at")).toLocalDate(),
                                rs.getString("bill_no"), rs.getString("product_name"), rs.getString("batch_no"),
                                Quantity.display(rs.getInt("units"), rs.getInt("pack_size"), rs.getString("unit")),
                                Schedule.valueOf(rs.getString("schedule")), rs.getString("patient_name"),
                                rs.getString("patient_address"), rs.getString("doctor_name"),
                                rs.getString("doctor_address")));
                    }
                }
            }
            return entries;
        });
    }

    public static void writeCsv(List<RegisterEntry> entries, Writer out) throws IOException {
        CSVPrinter csv = new CSVPrinter(out, CSVFormat.DEFAULT.builder().setHeader(HEADER).get());
        for (RegisterEntry e : entries) {
            csv.printRecord(e.date().format(DATE), e.billNo(), e.productName(), e.batchNo(), e.quantity(),
                    e.schedule().name(), e.patientName(), e.patientAddress(), e.doctorName(), e.doctorAddress());
        }
        csv.flush();
    }
}
