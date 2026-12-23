package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.sync.TestShop.DOLO_CSV;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.db.Database;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A shop hub on a server, the main counter in the shop, a counter beside it, and the owner's laptop at home, all in
 * one test: the main counter fills the hub, and changes travel between the shop and the laptop through it.
 */
class HubTest {
    @TempDir
    Path dir;

    private final List<AutoCloseable> open = new ArrayList<>();
    private TestShop main;
    private String key;
    private SyncServer mainServer;
    private ShopHub hub;
    private String hubAddr;
    private HubLink link;

    @BeforeEach
    void startShopAndHub() throws IOException {
        main = new TestShop(1, CLOCK);
        open.add(main);
        main.settings.put("shop.name", "SAI MEDICALS");
        key = ShopKey.generate();
        main.settings.put("counter.shop_key", key);
        main.settings.put("printer.receipt", "TVS RP3160");
        main.importInvoice("INV-1", DOLO_CSV);
        mainServer = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
        mainServer.start(0, 0);
        hub = ShopHub.start(dir.resolve("hub"), 0, key, CLOCK);
        hubAddr = "127.0.0.1:" + hub.port();
        link = new HubLink(main.db, main.applier, main.log, main.settings, CLOCK);
    }

    @AfterEach
    void stop() throws Exception {
        mainServer.stop();
        hub.close();
        for (AutoCloseable c : open.reversed()) {
            c.close();
        }
    }

    /** The hub's data, read through a counter's repositories. */
    private TestShop hubData() {
        return new TestShop(hub.database(), CLOCK);
    }

    @Test
    void theMainCounterFillsAnEmptyHubWithTheShop() {
        main.sell(main.dolo(), 20);
        link.turnOn(hubAddr);
        assertThat(link.syncOnce()).isEqualTo(new SyncStatus(true, LocalDateTime.of(2026, 12, 17, 14, 0), 0, ""));
        TestShop onHub = hubData();
        assertThat(onHub.bills.billsOn(TODAY)).hasSize(1);
        assertThat(onHub.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(100);
        assertThat(onHub.settings.load().name()).isEqualTo("SAI MEDICALS");
        assertThat(onHub.settings.get("printer.receipt", "none")).isEqualTo("none");   // the hub prints nothing
        assertThat(onHub.settings.get("counter.shop_key", "")).isEqualTo(key);
        assertThat(onHub.log.lastSeq()).isEqualTo(main.log.lastSeq());
    }

    /** A laptop away from the shop, joined through the hub. */
    private TestShop joinLaptop(String name) throws IOException {
        Database db = Database.open(dir.resolve(name + ".db"));
        open.add(db);
        SyncClient.join(db, CLOCK, hubAddr, ShopKey.display(key), name);
        return new TestShop(db, CLOCK);
    }

    private SyncClient clientOf(TestShop counter) {
        return new SyncClient(counter.db, counter.applier, counter.log, counter.settings, CLOCK,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), mainServer.discoveryPort()));
    }

    @Test
    void aLaptopJoinsThroughTheHubWithANumberTheShopNeverGives() throws IOException {
        main.sell(main.dolo(), 20);
        link.turnOn(hubAddr);
        link.syncOnce();
        TestShop laptop = joinLaptop("laptop");
        assertThat(laptop.settings.counterNumber()).isEqualTo(10);
        assertThat(laptop.settings.counterRole()).isEqualTo(CounterRole.JOINED);
        assertThat(laptop.settings.get("counter.main_address", "")).isEqualTo(hubAddr);
        assertThat(laptop.bills.billsOn(TODAY)).hasSize(1);
        assertThat(laptop.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(100);
        assertThat(laptop.settings.get(SyncServer.HUB_SEEDED, "none")).isEqualTo("none");
        assertThat(laptop.settings.get(HubLink.ADDRESS, "none")).isEqualTo("none");
        assertThat(joinLaptop("tablet").settings.counterNumber()).isEqualTo(11);
    }

    @Test
    void anEmptyHubTellsALaptopToStartFromTheMainCounter() throws IOException {
        Database laptop = Database.open(dir.resolve("laptop.db"));
        open.add(laptop);
        assertThatThrownBy(() -> SyncClient.join(laptop, CLOCK, hubAddr, key, "Owner's laptop"))
                .isInstanceOf(SyncException.class)
                .hasMessage("The shop hub has no shop data yet. Turn on Sync with the shop hub on the main counter.");
        assertThat(new SettingsRepository(laptop, CLOCK).counterRole()).isEqualTo(CounterRole.STANDALONE);
    }
}
