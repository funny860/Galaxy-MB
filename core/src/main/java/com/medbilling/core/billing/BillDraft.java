package com.medbilling.core.billing;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.customer.Phone;
import com.medbilling.core.stock.Allocation;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchPicker;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.StockException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A bill being built at the counter, before it is saved. */
public final class BillDraft {
    private final BatchRepository batches;
    private final Clock clock;
    private final List<BillLine> lines = new ArrayList<>();
    private String customerPhone = "";
    private String customerName = "";
    private Prescription prescription = Prescription.NONE;

    public BillDraft(BatchRepository batches, Clock clock) {
        this.batches = batches;
        this.clock = clock;
    }

    /** Adds units of the item, earliest expiry first, merging into lines that already hold a batch. */
    public void addProduct(Product product, int units) {
        requirePositive(units);
        List<Allocation> picked = BatchPicker.pick(batches.findByProduct(product.id()), units, reservedFor(null),
                today());
        for (Allocation a : picked) {
            merge(product, a.batch(), a.units());
        }
    }

    /** Adds units from one batch (a scanned sticker or GS1 code). */
    public void addBatch(Product product, Batch batch, int units) {
        requirePositive(units);
        Batch current = batches.findById(batch.id()).orElse(batch);
        if (Expiry.isExpired(current.expiry(), today())) {
            throw new StockException("Batch " + current.batchNo() + " expired (Exp " + Expiry.format(current.expiry())
                    + ")");
        }
        int available = current.unitsInStock() - reservedFor(null).getOrDefault(current.id(), 0);
        if (available < units) {
            throw new StockException("Only " + Math.max(0, available) + " units in stock");
        }
        merge(product, current, units);
    }

    public void setUnits(int index, int units) {
        requirePositive(units);
        BillLine line = lines.get(index);
        Batch batch = batches.findById(line.batchId()).orElseThrow();
        int available = batch.unitsInStock() - reservedFor(index).getOrDefault(batch.id(), 0);
        if (available < units) {
            throw new StockException("Only " + Math.max(0, available) + " units in stock");
        }
        lines.set(index, line.withUnits(units));
    }

    public void setLineDiscount(int index, int basisPoints) {
        checkDiscount(basisPoints);
        lines.set(index, lines.get(index).withDiscount(basisPoints));
    }

    public void setAllDiscounts(int basisPoints) {
        checkDiscount(basisPoints);
        lines.replaceAll(l -> l.withDiscount(basisPoints));
    }

    public void removeLine(int index) {
        lines.remove(index);
    }

    public void setCustomer(String phone, String name) {
        customerPhone = Phone.normalize(phone);
        customerName = name == null ? "" : name.strip();
    }

    public String customerPhone() {
        return customerPhone;
    }

    public String customerName() {
        return customerName;
    }

    public void setPrescription(Prescription p) {
        prescription = p == null ? Prescription.NONE : p;
    }

    public Prescription prescription() {
        return prescription;
    }

    public List<BillLine> lines() {
        return List.copyOf(lines);
    }

    public BillTotals totals() {
        return BillCalculator.calculate(lines);
    }

    public boolean needsRegisterDetails() {
        return lines.stream().anyMatch(l -> l.schedule().needsRegister());
    }

    /** Blank prescription fields the register needs, in form order. */
    public List<String> missingPrescriptionFields() {
        List<String> missing = new ArrayList<>();
        if (!needsRegisterDetails()) {
            return missing;
        }
        boolean needsAddress = lines.stream().anyMatch(l -> l.schedule().needsPatientAddress());
        if (prescription.patientName().isBlank()) {
            missing.add("patient name");
        }
        if (needsAddress && prescription.patientAddress().isBlank()) {
            missing.add("patient address");
        }
        if (prescription.doctorName().isBlank()) {
            missing.add("doctor name");
        }
        if (prescription.doctorAddress().isBlank()) {
            missing.add("doctor address");
        }
        return missing;
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    public void clear() {
        lines.clear();
        customerPhone = "";
        customerName = "";
        prescription = Prescription.NONE;
    }

    private void merge(Product product, Batch batch, int units) {
        for (int i = 0; i < lines.size(); i++) {
            BillLine line = lines.get(i);
            if (line.batchId().equals(batch.id())) {
                lines.set(i, line.withUnits(line.units() + units));
                return;
            }
        }
        lines.add(BillLine.of(product, batch, units));
    }

    /** Units per batch already on this bill, leaving out the line at {@code skip} (null: none left out). */
    private Map<UUID, Integer> reservedFor(Integer skip) {
        Map<UUID, Integer> reserved = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            if (skip != null && skip == i) {
                continue;
            }
            reserved.merge(lines.get(i).batchId(), lines.get(i).units(), Integer::sum);
        }
        return reserved;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static void requirePositive(int units) {
        if (units <= 0) {
            throw new IllegalArgumentException("Quantity must be more than 0");
        }
    }

    private static void checkDiscount(int basisPoints) {
        if (basisPoints < 0 || basisPoints > 10_000) {
            throw new IllegalArgumentException("Discount must be between 0% and 100%");
        }
    }
}
