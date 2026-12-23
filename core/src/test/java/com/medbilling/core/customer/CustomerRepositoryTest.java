package com.medbilling.core.customer;

import static com.medbilling.core.TestData.CLOCK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.db.Database;
import com.medbilling.core.sync.ChangeLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CustomerRepositoryTest {
    private final Database db = Database.inMemory();
    private final CustomerRepository customers = new CustomerRepository(db, CLOCK);

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void phoneNumbersAreNormalized() {
        assertThat(Phone.normalize("98480 12345")).isEqualTo("9848012345");
        assertThat(Phone.normalize("+91 98480-12345")).isEqualTo("9848012345");
        assertThat(Phone.normalize("09848012345")).isEqualTo("9848012345");
        assertThat(Phone.normalize("  ")).isEqualTo("");
        assertThatThrownBy(() -> Phone.normalize("12345")).hasMessage("Phone number must have 10 digits");
    }

    @Test
    void latestNameWins() {
        customers.remember("9848012345", "Ravi");
        customers.remember("9848012345", "Ravi Kumar");
        assertThat(customers.nameFor("9848012345")).contains("Ravi Kumar");
        assertThat(customers.nameFor("9000000000")).isEmpty();
    }

    @Test
    void blankNameNeverReplacesAStoredOneAndSameNameIsNotLoggedAgain() {
        customers.remember("9848012345", "Ravi Kumar");
        customers.remember("9848012345", "");
        customers.remember("9848012345", "Ravi Kumar");
        customers.remember("9000000001", " ");
        assertThat(customers.nameFor("9848012345")).contains("Ravi Kumar");
        assertThat(customers.nameFor("9000000001")).isEmpty();
        assertThat(new ChangeLog(db).after(0, 0, 100)).hasSize(1);
    }
}
