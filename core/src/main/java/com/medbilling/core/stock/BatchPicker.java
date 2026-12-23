package com.medbilling.core.stock;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Chooses batches earliest expiry first, never expired ones. */
public final class BatchPicker {
    private BatchPicker() {
    }

    /**
     * Takes {@code units} from the batches, earliest expiry first (ties in list order), spilling into the next
     * batch. {@code reserved} holds units per batch already on other open bills.
     */
    public static List<Allocation> pick(List<Batch> batches, int units, Map<UUID, Integer> reserved, LocalDate today) {
        List<Batch> sellable = batches.stream()
                .filter(b -> !Expiry.isExpired(b.expiry(), today))
                .filter(b -> b.unitsInStock() > 0)
                .sorted(Comparator.comparing(Batch::expiry))
                .toList();
        int total = 0;
        for (Batch b : sellable) {
            total += available(b, reserved);
        }
        if (total == 0) {
            YearMonth latestExpired = batches.stream()
                    .filter(b -> Expiry.isExpired(b.expiry(), today) && b.unitsInStock() > 0)
                    .map(Batch::expiry)
                    .max(Comparator.naturalOrder())
                    .orElse(null);
            if (latestExpired != null) {
                throw new StockException("Only expired stock (Exp " + Expiry.format(latestExpired) + ")");
            }
            throw new StockException("Out of stock");
        }
        if (total < units) {
            throw new StockException("Only " + total + " units in stock");
        }
        List<Allocation> picked = new ArrayList<>();
        int left = units;
        for (Batch b : sellable) {
            if (left == 0) {
                break;
            }
            int take = Math.min(left, available(b, reserved));
            if (take > 0) {
                picked.add(new Allocation(b, take));
                left -= take;
            }
        }
        return picked;
    }

    private static int available(Batch b, Map<UUID, Integer> reserved) {
        return Math.max(0, b.unitsInStock() - reserved.getOrDefault(b.id(), 0));
    }
}
