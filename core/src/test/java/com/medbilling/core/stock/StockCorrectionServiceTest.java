package com.medbilling.core.stock;

import static com.medbilling.core.TestData.CLOCK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.medbilling.core.TestData;
import com.medbilling.core.TestData.MutableClock;
import com.medbilling.core.db.Database;
import com.medbilling.core.staff.Session;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRepository;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.sync.Change;
import com.medbilling.core.sync.ChangeLog;
import java.time.Duration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class StockCorrectionServiceTest {
    private final Database db = TestData.seededDb();
    private final MutableClock clock = new MutableClock(CLOCK);
    private final BatchRepository batches = new BatchRepository(db, clock);
    private final StockCorrectionService corrections = new StockCorrectionService(db, clock);
    private final Batch dl1 = batches.findByShortCode("MB0000001").orElseThrow();   // DOLO, 140 units

    @AfterEach
    void close() {
        db.close();
    }

    private int units() {
        return batches.findById(dl1.id()).orElseThrow().unitsInStock();
    }

    @Test
    void newCountSetsTheStockAndKeepsTheDifference() {
        StockCorrection c = corrections.setCount(dl1.id(), 120, CorrectionReason.COUNT_CORRECTION, "Shelf count");
        assertThat(c.unitsBefore()).isEqualTo(140);
        assertThat(c.delta()).isEqualTo(-20);
        assertThat(c.unitsAfter()).isEqualTo(120);
        assertThat(c.createdAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
        assertThat(units()).isEqualTo(120);
    }

    @Test
    void aCorrectionMadeWhileRaviIsSignedInRecordsRavi() {
        Session session = new Session(new StaffRepository(db, clock));
        session.add("Asha", "2580", StaffRole.OWNER);
        Staff ravi = session.add("Ravi", "1111", StaffRole.STAFF);
        session.signIn(ravi.id(), "1111");
        StockCorrection c = new StockCorrectionService(db, clock, session)
                .takeOff(dl1.id(), 5, CorrectionReason.DAMAGED, "");
        assertThat(c.madeBy()).isEqualTo("Ravi");
        assertThat(corrections.history(dl1.id())).extracting(StockCorrection::madeBy).containsExactly("Ravi");
    }

    @Test
    void withLoginsOffACorrectionRecordsNobody() {
        Session session = new Session(new StaffRepository(db, clock));
        StockCorrection c = new StockCorrectionService(db, clock, session)
                .setCount(dl1.id(), 120, CorrectionReason.COUNT_CORRECTION, "");
        assertThat(c.madeBy()).isEmpty();
        assertThat(corrections.history(dl1.id())).extracting(StockCorrection::madeBy).containsExactly("");
    }

    @Test
    void aNewCountCanBeHigherThanTheStock() {
        corrections.setCount(dl1.id(), 160, CorrectionReason.COUNT_CORRECTION, "");
        assertThat(units()).isEqualTo(160);
    }

    @Test
    void takingOffKeepsTheReasonAndNoteInTheBatchHistory() {
        corrections.takeOff(dl1.id(), 20, CorrectionReason.DAMAGED, "  Wet in the rain ");
        assertThat(units()).isEqualTo(120);
        assertThat(corrections.history(dl1.id()))
                .extracting(StockCorrection::reason, StockCorrection::note, StockCorrection::delta)
                .containsExactly(tuple(CorrectionReason.DAMAGED, "Wet in the rain", -20));
    }

    @Test
    void historyIsNewestFirstAndOnlyForTheBatch() {
        Batch cf1 = batches.findByShortCode("MB0000002").orElseThrow();
        corrections.takeOff(dl1.id(), 10, CorrectionReason.EXPIRED, "");
        clock.advance(Duration.ofMinutes(5));
        corrections.takeOff(cf1.id(), 10, CorrectionReason.RETURNED_TO_DISTRIBUTOR, "");
        clock.advance(Duration.ofMinutes(5));
        corrections.setCount(dl1.id(), 100, CorrectionReason.COUNT_CORRECTION, "");
        assertThat(corrections.history(dl1.id()))
                .extracting(StockCorrection::reason, StockCorrection::unitsBefore, StockCorrection::delta)
                .containsExactly(tuple(CorrectionReason.COUNT_CORRECTION, 130, -30),
                        tuple(CorrectionReason.EXPIRED, 140, -10));
    }

    @Test
    void reasonsReadAsThePharmacistSaysThem() {
        assertThat(CorrectionReason.values()).extracting(CorrectionReason::label).containsExactly("Damaged",
                "Expired", "Count correction", "Returned to distributor", "Other");
    }

    @Test
    void mistakesAreRefusedWithWhatToDo() {
        assertThatThrownBy(() -> corrections.setCount(dl1.id(), 140, CorrectionReason.COUNT_CORRECTION, ""))
                .hasMessage("The stock is already 140 units. Type the count you found.");
        assertThatThrownBy(() -> corrections.setCount(dl1.id(), -1, CorrectionReason.COUNT_CORRECTION, ""))
                .hasMessage("The count can't be below zero");
        assertThatThrownBy(() -> corrections.takeOff(dl1.id(), 0, CorrectionReason.DAMAGED, ""))
                .hasMessage("Type how many to take off");
        assertThatThrownBy(() -> corrections.takeOff(dl1.id(), 150, CorrectionReason.DAMAGED, ""))
                .hasMessage("Only 140 units are in stock. To set the stock, use New count.");
        assertThatThrownBy(() -> corrections.takeOff(dl1.id(), 10, CorrectionReason.OTHER, " "))
                .hasMessage("Write what happened in the note");
        assertThat(units()).isEqualTo(140);
        assertThat(corrections.history(dl1.id())).isEmpty();
    }

    @Test
    void aCorrectionIsLoggedAsADeltaForTheOtherCounters() {
        StockCorrection c = corrections.takeOff(dl1.id(), 20, CorrectionReason.DAMAGED, "");
        Change logged = new ChangeLog(db).after(0, 0, 1000).stream()
                .filter(ch -> ch.kind().equals("stock-correction")).findFirst().orElseThrow();
        assertThat(logged.entity()).isEqualTo(c.id().toString());
        JsonObject body = JsonParser.parseString(logged.body()).getAsJsonObject();
        assertThat(body.get("batchId").getAsString()).isEqualTo(dl1.id().toString());
        assertThat(body.get("delta").getAsInt()).isEqualTo(-20);
        assertThat(body.get("reason").getAsString()).isEqualTo("DAMAGED");
    }
}
