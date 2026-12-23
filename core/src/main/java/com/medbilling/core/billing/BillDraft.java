package com.medbilling.core.billing;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.customer.Phone;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.stock.Allocation;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchPicker;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.StockException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A bill being built at the counter, before it is saved. */
public final class BillDraft {
    private final UUID id;
    private final LocalDateTime createdAt;
    private final BatchRepository batches;
    private final Reservations reservations;
    private final Clock clock;
    private final List<BillLine> lines = new ArrayList<>();
    private String customerPhone = "";
    private String customerName = "";
    private Prescription prescription = Prescription.NONE;
    private PaymentMode paymentMode = PaymentMode.CASH;
    private LocalDateTime updatedAt;
    private Runnable onChange = () -> { };

    /** A new bill on its own: a fresh id, started now, sharing stock with no other bill. */
    public BillDraft(BatchRepository batches, Clock clock) {
        this(UUID.randomUUID(), Timestamps.now(clock), batches, Reservations.NONE, clock);
    }

    public BillDraft(UUID id, LocalDateTime createdAt, BatchRepository batches, Reservations reservations,
            Clock clock) {
        this.id = id;
        this.createdAt = createdAt;
        this.batches = batches;
        this.reservations = reservations;
        this.clock = clock;
        this.updatedAt = createdAt;
    }

    public UUID id() {
        return id;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    /** When the bill last changed; starts at {@link #createdAt()}. */
    public LocalDateTime updatedAt() {
        return updatedAt;
    }

    /** What the counter shows on the bill's tab: the customer's name, else phone, else Walk-in. */
    public String label() {
        if (!customerName.isEmpty()) {
            return customerName;
        }
        return customerPhone.isEmpty() ? "Walk-in" : customerPhone;
    }

    /** Runs after every change. */
    public void setOnChange(Runnable onChange) {
        this.onChange = onChange == null ? () -> { } : onChange;
    }

    /** Adds units of the item, earliest expiry first, merging into lines that already hold a batch. */
    public void addProduct(Product product, int units) {
        requirePositive(units);
        Map<UUID, Integer> others = reservations.heldByOthers(id);
        Map<UUID, Integer> reserved = reservedFor(null);
        others.forEach((batch, held) -> reserved.merge(batch, held, Integer::sum));
        List<Batch> productBatches = batches.findByProduct(product.id());
        int heldElsewhere = productBatches.stream().mapToInt(b -> others.getOrDefault(b.id(), 0)).sum();
        List<Allocation> picked;
        try {
            picked = BatchPicker.pick(productBatches, units, reserved, today());
        } catch (StockException e) {
            if (heldElsewhere == 0) {
                throw e;
            }
            int available = productBatches.stream()
                    .filter(b -> !Expiry.isExpired(b.expiry(), today()))
                    .mapToInt(b -> Math.max(0, b.unitsInStock() - reserved.getOrDefault(b.id(), 0)))
                    .sum();
            throw shortfall(available, heldElsewhere);
        }
        for (Allocation a : picked) {
            merge(product, a.batch(), a.units());
        }
        changed();
    }

    /** Adds units from one batch (a scanned sticker or GS1 code). */
    public void addBatch(Product product, Batch batch, int units) {
        requirePositive(units);
        Batch current = batches.findById(batch.id()).orElse(batch);
        if (Expiry.isExpired(current.expiry(), today())) {
            throw new StockException("Batch " + current.batchNo() + " expired (Exp " + Expiry.format(current.expiry())
                    + ")");
        }
        checkBatchStock(current, reservedFor(null).getOrDefault(current.id(), 0), units);
        merge(product, current, units);
        changed();
    }

    public void setUnits(int index, int units) {
        requirePositive(units);
        BillLine line = lines.get(index);
        Batch batch = batches.findById(line.batchId()).orElseThrow();
        checkBatchStock(batch, reservedFor(index).getOrDefault(batch.id(), 0), units);
        lines.set(index, line.withUnits(units));
        changed();
    }

    public void setLineDiscount(int index, int basisPoints) {
        checkDiscount(basisPoints);
        lines.set(index, lines.get(index).withDiscount(basisPoints));
        changed();
    }

    public void setAllDiscounts(int basisPoints) {
        checkDiscount(basisPoints);
        lines.replaceAll(l -> l.withDiscount(basisPoints));
        changed();
    }

    public void removeLine(int index) {
        lines.remove(index);
        changed();
    }

    public void setCustomer(String phone, String name) {
        customerPhone = Phone.normalize(phone);
        customerName = name == null ? "" : name.strip();
        changed();
    }

    public String customerPhone() {
        return customerPhone;
    }

    public String customerName() {
        return customerName;
    }

    public void setPrescription(Prescription p) {
        prescription = p == null ? Prescription.NONE : p;
        changed();
    }

    public Prescription prescription() {
        return prescription;
    }

    /** How the customer is paying; Cash until chosen. */
    public PaymentMode paymentMode() {
        return paymentMode;
    }

    public void setPaymentMode(PaymentMode mode) {
        paymentMode = mode == null ? PaymentMode.CASH : mode;
        changed();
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
        paymentMode = PaymentMode.CASH;
        changed();
    }

    /** True when nothing on the bill is worth keeping: no lines, no customer. */
    boolean isBlank() {
        return lines.isEmpty() && customerPhone.isEmpty() && customerName.isEmpty();
    }

    /** Puts back a stored bill without stock checks or change notices. */
    void restore(List<BillLine> storedLines, String phone, String name, Prescription p, LocalDateTime lastChange) {
        lines.clear();
        lines.addAll(storedLines);
        customerPhone = phone;
        customerName = name;
        prescription = p;
        updatedAt = lastChange;
    }

    private void changed() {
        updatedAt = Timestamps.now(clock);
        onChange.run();
    }

    private void checkBatchStock(Batch batch, int onThisBill, int units) {
        int heldElsewhere = reservations.heldByOthers(id).getOrDefault(batch.id(), 0);
        int available = batch.unitsInStock() - onThisBill - heldElsewhere;
        if (available < units) {
            throw shortfall(Math.max(0, available), heldElsewhere);
        }
    }

    private static StockException shortfall(int available, int heldElsewhere) {
        String message = available == 0 ? "Out of stock" : "Only " + available + " units in stock";
        return new StockException(heldElsewhere > 0 ? message + " (" + heldElsewhere + " on other open bills)"
                : message);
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
