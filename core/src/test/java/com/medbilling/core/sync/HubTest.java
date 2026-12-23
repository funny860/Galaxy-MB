package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.sync.TestShop.DOLO_CSV;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.db.Database;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.stock.CorrectionReason;
import com.medbilling.core.stock.StockCorrection;
import com.medbilling.core.stock.StockCorrectionService;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

    /** A counter beside the main counter, joined to it over the shop network. */
    private TestShop joinInShop(String name) throws IOException {
        Database db = Database.open(dir.resolve(name + ".db"));
        open.add(db);
        SyncClient.join(db, CLOCK, "127.0.0.1:" + mainServer.port(), key, name);
        return new TestShop(db, CLOCK);
    }

    private static int stockOf(TestShop counter) {
        return counter.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock();
    }

    @Test
    void changesReachEveryCounterThroughTheHub() throws IOException {
        TestShop c2 = joinInShop("c2");
        link.turnOn(hubAddr);
        link.syncOnce();
        TestShop laptop = joinLaptop("laptop");
        SyncClient c2Sync = clientOf(c2);
        SyncClient laptopSync = clientOf(laptop);

        c2.sell(c2.dolo(), 20);
        assertThat(c2Sync.syncOnce().connected()).isTrue();
        assertThat(link.syncOnce().connected()).isTrue();
        assertThat(laptopSync.syncOnce().connected()).isTrue();
        assertThat(laptop.bills.findByNumber("26-27/C2-000001")).isPresent();
        assertThat(stockOf(laptop)).isEqualTo(100);

        laptop.sell(laptop.dolo(), 10);
        laptop.customers.remember("9848012345", "Ravi Kumar");
        laptop.staff.add("Asha", "2580", StaffRole.OWNER);
        assertThat(laptopSync.syncOnce().unsentBills()).isZero();
        assertThat(link.syncOnce()).isEqualTo(new SyncStatus(true, LocalDateTime.of(2026, 12, 17, 14, 0), 0, ""));
        assertThat(c2Sync.syncOnce().connected()).isTrue();
        for (TestShop counter : List.of(main, c2, laptop, hubData())) {
            assertThat(counter.bills.findByNumber("26-27/C10-000001")).isPresent();
            assertThat(counter.bills.findByNumber("26-27/C2-000001")).isPresent();
            assertThat(stockOf(counter)).isEqualTo(90);
            assertThat(counter.customers.nameFor("9848012345")).contains("Ravi Kumar");
            assertThat(counter.staff.all()).extracting(Staff::name).containsExactly("Asha");
        }
    }

    /**
     * Everyone changes things while apart, the same customer included, and then they reconnect in the given order,
     * three times over (a change may need three hops: counter, main counter, hub, laptop).
     */
    @ParameterizedTest
    @ValueSource(strings = {"c2 link laptop", "c2 laptop link", "link c2 laptop", "link laptop c2",
            "laptop c2 link", "laptop link c2"})
    void apartAndBackInAnyOrderEveryCounterEndsTheSame(String order) throws IOException {
        TestShop c2 = joinInShop("c2");
        link.turnOn(hubAddr);
        link.syncOnce();
        TestShop laptop = joinLaptop("laptop");
        Map<String, Runnable> syncs = Map.of("c2", clientOf(c2)::syncOnce, "link", link::syncOnce,
                "laptop", clientOf(laptop)::syncOnce);

        main.sell(main.dolo(), 10);
        main.customers.remember("9848012345", "Ravi at the main counter");
        main.staff.add("Asha", "2580", StaffRole.OWNER);
        main.products.edit(main.dolo().withGenericName("Paracetamol 650"));
        c2.sell(c2.dolo(), 5);
        c2.customers.remember("9848012345", "Ravi at counter 2");
        laptop.sell(laptop.dolo(), 7);
        laptop.customers.remember("9848012345", "Ravi on the laptop");
        laptop.customers.remember("9700000001", "Sita");
        Staff ravi = laptop.staff.add("Ravi", "1111", StaffRole.STAFF);
        UUID dl1 = laptop.batches.findByShortCode("MB0000001").orElseThrow().id();
        new StockCorrectionService(laptop.db, CLOCK).takeOff(dl1, 3, CorrectionReason.DAMAGED, "Strip torn");
        laptop.barcodes.link("8901234567890", laptop.dolo().id());

        for (int round = 0; round < 3; round++) {
            for (String who : order.split(" ")) {
                syncs.get(who).run();
            }
        }

        Set<UUID> ids = idsOf(main);
        for (TestShop counter : List.of(main, c2, laptop, hubData())) {
            assertThat(idsOf(counter)).isEqualTo(ids);
            assertThat(counter.log.after(0, 0, Integer.MAX_VALUE)).hasSize(ids.size());   // nothing twice
            assertThat(stockOf(counter)).isEqualTo(120 - 10 - 5 - 7 - 3);
            assertThat(counter.dolo().genericName()).isEqualTo("Paracetamol 650");
            assertThat(counter.barcodes.findProductId("8901234567890")).contains(counter.dolo().id());
            assertThat(new StockCorrectionService(counter.db, CLOCK).history(dl1))
                    .extracting(StockCorrection::note).containsExactly("Strip torn");
            assertThat(counter.bills.billsOn(TODAY)).extracting(Bill::billNo)
                    .containsExactlyInAnyOrder("26-27/000001", "26-27/C2-000001", "26-27/C10-000001");
            assertThat(counter.customers.nameFor("9848012345")).contains("Ravi on the laptop");   // the higher number
            assertThat(counter.customers.nameFor("9700000001")).contains("Sita");
            assertThat(counter.staff.all()).extracting(Staff::name).containsExactlyInAnyOrder("Asha", "Ravi");
            assertThat(counter.staff.pinMatches(ravi.id(), "1111")).isTrue();
        }
    }

    private static Set<UUID> idsOf(TestShop counter) {
        return counter.log.after(0, 0, Integer.MAX_VALUE).stream().map(Change::id).collect(Collectors.toSet());
    }

    /** What the hub answers a counter that asks for every change after {@code after} and sends none. */
    private List<Change> hubAnswers(int counter, long after) throws Exception {
        JsonObject ask = new JsonObject();
        ask.addProperty("counter", counter);
        ask.addProperty("schema", main.db.schemaVersion());
        ask.addProperty("sync", SyncServer.SYNC_VERSION);
        ask.addProperty("after", after);
        ask.add("changes", new JsonArray());
        byte[] reply = SyncClient.post(SyncClient.newHttp(), hubAddr, "/sync", ShopKey.derive(key), "sync",
                ask.toString().getBytes(StandardCharsets.UTF_8), Duration.ofSeconds(10));
        return List.of(Json.gson().fromJson(SyncClient.json(reply).get("changes"), Change[].class));
    }

    @Test
    void theHubSendsTheMainCounterOnlyWhatWasMadeAwayFromTheShop() throws Exception {
        TestShop c2 = joinInShop("c2");
        link.turnOn(hubAddr);
        link.syncOnce();
        TestShop laptop = joinLaptop("laptop");
        c2.sell(c2.dolo(), 20);
        clientOf(c2).syncOnce();
        link.syncOnce();
        laptop.sell(laptop.dolo(), 10);
        clientOf(laptop).syncOnce();
        assertThat(hubAnswers(1, 0)).isNotEmpty().extracting(Change::counter).containsOnly(10);
        assertThat(hubAnswers(10, 0)).extracting(Change::counter).contains(1, 2).doesNotContain(10);
    }

    @Test
    void theMainCounterSendsTheHubOnlyWhatWasMadeInTheShop() {
        List<Change> mixed = List.of(1, 2, 9, 10, 12).stream()
                .map(n -> new Change(n, UUID.randomUUID(), n, "customer", "98480" + n, "{}", LocalDateTime.now(CLOCK)))
                .toList();
        assertThat(HubLink.shopSide(mixed)).extracting(Change::counter).containsExactly(1, 2, 9);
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
    void aWrongKeyIsRefusedEitherWay() throws IOException {
        main.settings.put("counter.shop_key", ShopKey.generate());   // the hub was given the old key
        link.turnOn(hubAddr);
        SyncStatus s = link.syncOnce();
        assertThat(s.connected()).isFalse();
        assertThat(s.problem()).isEqualTo("Wrong shop key");
        assertThat(hub.filled()).isFalse();
        Database laptop = Database.open(dir.resolve("laptop.db"));
        open.add(laptop);
        assertThatThrownBy(() -> SyncClient.join(laptop, CLOCK, hubAddr, ShopKey.generate(), "Owner's laptop"))
                .isInstanceOf(WrongKeyException.class);
    }

    @Test
    void aHubKeepsTheShopAndItsKeyWhenItStartsAgain() throws IOException {
        main.sell(main.dolo(), 20);
        link.turnOn(hubAddr);
        link.syncOnce();
        Path data = dir.resolve("hub");
        hub.close();
        hub = ShopHub.start(data, 0, null, CLOCK);
        assertThat(hub.filled()).isTrue();
        link.turnOn("127.0.0.1:" + hub.port());
        main.sell(main.dolo(), 10);
        assertThat(link.syncOnce().connected()).isTrue();
        assertThat(hubData().bills.billsOn(TODAY)).hasSize(2);
        assertThat(Files.list(data.resolve("backups")).toList()).hasSize(1);
    }

    @Test
    void aHubWillNotStartWithoutTheShopKey() {
        assertThatThrownBy(() -> ShopHub.start(dir.resolve("other-hub"), 0, null, CLOCK))
                .isInstanceOf(SyncException.class)
                .hasMessage("The shop hub needs the shop key the first time it starts. Start it with "
                        + "MEDBILLING_SHOP_KEY set to the key shown on the main counter, under Settings > Counters.");
        assertThatThrownBy(() -> ShopHub.start(dir.resolve("other-hub"), 0, "ABCD", CLOCK))
                .hasMessage("The shop key has 16 letters and digits");
    }

    @Test
    void aHubStartsFromTheCommandLine() {
        try (ShopHub fromArgs = ShopHub.fromArgs(List.of("--hub", "--port", "0", "--data",
                dir.resolve("cli-hub").toString()), Map.of("MEDBILLING_SHOP_KEY", ShopKey.display(key)), CLOCK)) {
            assertThat(fromArgs.port()).isPositive();
            assertThat(new SettingsRepository(fromArgs.database(), CLOCK).get("counter.shop_key", "")).isEqualTo(key);
        }
        assertThatThrownBy(() -> ShopHub.fromArgs(List.of("--hub", "--colour"), Map.of(), CLOCK))
                .hasMessage("Usage: java -jar medbilling.jar --hub [--port 47800] [--data <folder>]");
    }

    @Test
    void theShopKeepsBillingWhileTheHubIsDownAndCatchesUp() throws IOException {
        link.turnOn(hubAddr);
        link.syncOnce();
        Path data = dir.resolve("hub");
        hub.close();
        main.sell(main.dolo(), 10);
        main.sell(main.dolo(), 10);
        SyncStatus down = link.syncOnce();
        assertThat(down).isEqualTo(new SyncStatus(false, LocalDateTime.of(2026, 12, 17, 14, 0), 2,
                "Shop hub not reachable"));
        hub = ShopHub.start(data, 0, null, CLOCK);
        link.turnOn("127.0.0.1:" + hub.port());
        assertThat(link.syncOnce().unsentBills()).isZero();
        assertThat(hubData().bills.billsOn(TODAY)).hasSize(2);
    }

    @Test
    void aHubThatLostItsDataIsFilledAgain() throws IOException {
        link.turnOn(hubAddr);
        link.syncOnce();
        main.sell(main.dolo(), 10);
        link.syncOnce();
        hub.close();
        hub = ShopHub.start(dir.resolve("new-server"), 0, key, CLOCK);
        link.turnOn("127.0.0.1:" + hub.port());
        main.sell(main.dolo(), 10);
        assertThat(link.syncOnce().connected()).isTrue();
        assertThat(hubData().bills.billsOn(TODAY)).hasSize(2);
        assertThat(idsOf(hubData())).isEqualTo(idsOf(main));
    }

    @Test
    void aCounterInTheShopCannotUseTheHubDirectly() throws Exception {
        joinInShop("c2");
        link.turnOn(hubAddr);
        link.syncOnce();
        assertThatThrownBy(() -> hubAnswers(2, 0)).hasMessage("This counter is not joined to this main counter");
    }

    @Test
    void aLaptopInTheShopWhileTheHubIsDownWaitsForTheHub() throws IOException {
        link.turnOn(hubAddr);
        link.syncOnce();
        TestShop laptop = joinLaptop("laptop");
        hub.close();
        hub = ShopHub.start(dir.resolve("spare"), 0, key, CLOCK);   // something for the test's end to close
        SyncStatus s = clientOf(laptop).syncOnce();      // the main counter is on this network, but not its hub
        assertThat(s.connected()).isFalse();
        assertThat(s.problem()).isEqualTo("Main counter not reachable");
        assertThat(laptop.settings.get("counter.main_address", "")).isEqualTo(hubAddr);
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
