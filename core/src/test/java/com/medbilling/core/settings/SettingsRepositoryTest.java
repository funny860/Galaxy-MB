package com.medbilling.core.settings;

import static com.medbilling.core.TestData.CLOCK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SettingsRepositoryTest {
    private final Database db = Database.inMemory();
    private final SettingsRepository settings = new SettingsRepository(db, CLOCK);

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void shopProfileStartsWithDefaultsAndRoundTrips() {
        assertThat(settings.load()).isEqualTo(ShopProfile.defaults());
        var shop = new ShopProfile("SAI MEDICALS", "12 MG Road, Hyderabad", "9800000000", "36ABCDE1234F1Z5",
                "20B/123 21B/124", "TVS RP3160", 32, "TSC TE244");
        settings.save(shop);
        assertThat(settings.load()).isEqualTo(shop);
    }

    @Test
    void draftExpiryDefaultsToAnHourAndAcceptsZeroToADay() {
        assertThat(settings.draftExpiryMinutes()).isEqualTo(60);
        settings.setDraftExpiryMinutes(15);
        assertThat(settings.draftExpiryMinutes()).isEqualTo(15);
        settings.setDraftExpiryMinutes(0);
        assertThat(settings.draftExpiryMinutes()).isZero();
        assertThatThrownBy(() -> settings.setDraftExpiryMinutes(1441))
                .hasMessage("Enter minutes from 0 to 1440 (0 keeps open bills until saved)");
        assertThatThrownBy(() -> settings.setDraftExpiryMinutes(-1))
                .hasMessage("Enter minutes from 0 to 1440 (0 keeps open bills until saved)");
        assertThat(settings.draftExpiryMinutes()).isZero();
    }

    @Test
    void largeTextIsOffUntilTurnedOn() {
        assertThat(settings.largeText()).isFalse();
        settings.setLargeText(true);
        assertThat(settings.largeText()).isTrue();
    }
}
