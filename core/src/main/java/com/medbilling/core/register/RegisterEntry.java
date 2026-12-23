package com.medbilling.core.register;

import com.medbilling.core.catalog.Schedule;
import java.time.LocalDate;

/** One Schedule H1 or X sale, as the register records it. */
public record RegisterEntry(LocalDate date, String billNo, String productName, String batchNo, String quantity,
        Schedule schedule, String patientName, String patientAddress, String doctorName, String doctorAddress) {
}
