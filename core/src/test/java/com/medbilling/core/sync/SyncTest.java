package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.sync.TestShop.DOLO_CSV;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.billing.DraftBook;
import com.medbilling.core.db.Database;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.vision.CameraSetting;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SyncTest {
    @TempDir
    Path dir;

    private TestShop main;
    private String key;
    private SyncServer server;
    private String addr;
    private Database c2db;
    private TestShop c2;
    private SyncClient client;

    @BeforeEach
    void startMain() throws IOException {
        main = new TestShop(1, CLOCK);
        main.settings.put("shop.name", "SAI MEDICALS");
        key = ShopKey.generate();
        main.settings.put("counter.shop_key", key);
        main.importInvoice("INV-1", DOLO_CSV);
        server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
        server.start(0, 0);
        addr = "127.0.0.1:" + server.port();
        c2db = Database.open(dir.resolve("c2.db"));
    }

    @AfterEach
    void stop() {
        server.stop();
        c2db.close();
        main.close();
    }

    private int joinC2() {
        int number = SyncClient.join(c2db, CLOCK, addr, ShopKey.display(key).toLowerCase(), "Counter by the door");
        c2 = new TestShop(c2db, CLOCK);
        client = new SyncClient(c2.db, c2.applier, c2.log, c2.settings, CLOCK,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()));
        return number;
    }

    @Test
    void counterJoinsWithACopyOfTheShop() {
        main.settings.save(new ShopProfile("SAI MEDICALS", "", "", "", "", "TVS RP3160", 32, ""));
        main.sell(main.dolo(), 20);
        new DraftBook(main.db, main.products, main.batches, CLOCK).newDraft().addProduct(main.dolo(), 10);
        assertThat(joinC2()).isEqualTo(2);
        assertThat(c2.settings.counterNumber()).isEqualTo(2);
        assertThat(c2.settings.counterRole()).isEqualTo(CounterRole.JOINED);
        assertThat(c2.bills.billsOn(TODAY)).hasSize(1);
        assertThat(c2.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(100);
        assertThat(c2.settings.load().name()).isEqualTo("SAI MEDICALS");
        assertThat(c2.settings.load().receiptPrinter()).isEmpty();        // printers are set on each counter
        assertThat(c2.settings.get("counter.shop_key", "")).isEqualTo(key);
        assertThat(c2.settings.get("counter.main_address", "")).isEqualTo(addr);
        assertThat(new DraftBook(c2.db, c2.products, c2.batches, CLOCK).open()).isEmpty();   // open bills stay put
        assertThat(server.counters()).containsExactly(new CounterInfo(2, "Counter by the door", null));
    }

    @Test
    void secondJoinGetsTheNextNumber() throws IOException {
        joinC2();
        try (Database c3db = Database.open(dir.resolve("c3.db"))) {
            assertThat(SyncClient.join(c3db, CLOCK, addr, key, "Back counter")).isEqualTo(3);
        }
        assertThat(server.counters()).extracting(CounterInfo::number).containsExactly(2, 3);
    }

    @Test
    void billsAndStockFlowBothWays() {
        joinC2();
        c2.sell(c2.dolo(), 20);
        SyncStatus s = client.syncOnce();
        assertThat(s).isEqualTo(new SyncStatus(true, LocalDateTime.of(2026, 12, 17, 14, 0), 0, ""));
        assertThat(main.bills.findByNumber("26-27/C2-000001")).isPresent();
        assertThat(main.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(100);
        main.importInvoice("INV-2", DOLO_CSV.replace("DL1", "DL2"));
        client.syncOnce();
        assertThat(c2.batches.findByShortCode("MB0000002").orElseThrow().unitsInStock()).isEqualTo(120);
        assertThat(server.counters().get(0).lastSeen()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
        assertThat(c2.log.after(0, 0, 1000)).extracting(Change::id)
                .doesNotHaveDuplicates()
                .containsAll(main.log.after(0, 0, 1000).stream().map(Change::id).toList());
    }

    @Test
    void staffComeWithTheCopyAndLaterOnesBySync() {
        main.staff.add("Asha", "2580", StaffRole.OWNER);
        joinC2();
        assertThat(c2.staff.all()).extracting(Staff::name).containsExactly("Asha");
        Staff ravi = main.staff.add("Ravi", "1111", StaffRole.STAFF);
        client.syncOnce();
        assertThat(c2.staff.pinMatches(ravi.id(), "1111")).isTrue();
    }

    @Test
    void manyChangesGoInSeveralRounds() {
        joinC2();
        for (int i = 0; i < 1203; i++) {
            c2.customers.remember(String.format("98480%05d", i), "Customer " + i);
        }
        assertThat(client.syncOnce().connected()).isTrue();
        assertThat(main.customers.nameFor("9848001202")).contains("Customer 1202");
        for (int i = 0; i < 1203; i++) {
            main.customers.remember(String.format("97000%05d", i), "Walk-in " + i);
        }
        client.syncOnce();
        assertThat(c2.customers.nameFor("9700001202")).contains("Walk-in 1202");
    }

    @Test
    void keepsBillingWhileMainIsDownAndFindsItAgain() throws Exception {
        joinC2();
        server.stop();
        c2.sell(c2.dolo(), 10);
        c2.sell(c2.dolo(), 10);
        SyncStatus down = client.syncOnce();
        assertThat(down.connected()).isFalse();
        assertThat(down.problem()).isEqualTo("Main counter not reachable");
        assertThat(down.unsentBills()).isEqualTo(2);
        assertThat(down.lastContact()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
        server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
        server.start(0, 0);                                    // the main PC came back on a new address
        client = new SyncClient(c2.db, c2.applier, c2.log, c2.settings, CLOCK,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()));
        assertThat(client.syncOnce().unsentBills()).isZero();
        assertThat(main.bills.billsOn(TODAY)).hasSize(2);
        assertThat(c2.settings.get("counter.main_address", "")).isEqualTo("127.0.0.1:" + server.port());
    }

    @Test
    void changedShopKeyIsReported() {
        joinC2();
        main.settings.put("counter.shop_key", ShopKey.generate());
        SyncStatus s = client.syncOnce();
        assertThat(s.connected()).isFalse();
        assertThat(s.problem()).isEqualTo("Wrong shop key");
    }

    @Test
    void standaloneCounterHasNothingToSync() {
        SyncClient alone = new SyncClient(main.db, main.applier, main.log, main.settings, CLOCK,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()));
        assertThat(alone.syncOnce()).isEqualTo(new SyncStatus(true, null, 0, ""));
    }

    @Test
    void joiningIsRefusedWithAReason() throws Exception {
        assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, "ABCD", "C"))
                .hasMessage("The shop key has 16 letters and digits");
        assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, ShopKey.generate(), "C"))
                .isInstanceOf(WrongKeyException.class).hasMessage("Wrong shop key");
        int closed;
        try (ServerSocket s = new ServerSocket(0)) {
            closed = s.getLocalPort();
        }
        assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, "127.0.0.1:" + closed, key, "C"))
                .hasMessage("No main counter at 127.0.0.1:" + closed);
        for (int n = 2; n <= 9; n++) {
            int k = n;
            main.db.inTransaction(c -> c.createStatement().executeUpdate(
                    "INSERT INTO counters VALUES (" + k + ", 'C', '2026-12-17T14:00:00', NULL)"));
        }
        assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, key, "C"))
                .hasMessage("This shop already has 9 counters");
        assertThat(new SettingsRepository(c2db, CLOCK).counterRole()).isEqualTo(CounterRole.STANDALONE);
    }

    @Test
    void bothSidesOfASyncRoundHearThatStaffChanged() {   // so each counter's window can ask who is there
        joinC2();
        List<Set<String>> onC2 = new CopyOnWriteArrayList<>();
        List<Set<String>> onMain = new CopyOnWriteArrayList<>();
        c2.applier.onApplied(onC2::add);
        main.applier.onApplied(onMain::add);
        main.staff.add("Asha", "2580", StaffRole.OWNER);
        client.syncOnce();
        assertThat(onC2).containsExactly(Set.of("staff"));
        c2.staff.add("Ravi", "1111", StaffRole.STAFF);
        client.syncOnce();
        assertThat(onMain).containsExactly(Set.of("staff"));
        client.syncOnce();                                     // nothing new either way: nobody is told
        assertThat(onC2).hasSize(1);
        assertThat(onMain).hasSize(1);
    }

    @Test
    void aPcWithBillsCannotJoin() {
        TestShop used = new TestShop(c2db, CLOCK);
        used.importInvoice("INV-9", DOLO_CSV);
        used.sell(used.dolo(), 10);
        assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, key, "C"))
                .hasMessage("This PC already has bills. Join from a fresh install.");
    }

    @Test
    void findsTheMainCounterOnTheNetwork() {
        assertThat(CounterFinder.find(new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()),
                Duration.ofMillis(500))).containsExactly(new FoundMain("SAI MEDICALS", "127.0.0.1", server.port()));
    }

    @Test
    void theCopyIsMadeAJoinedCounterBeforeItReplacesThisPc() {
        Path file = dir.resolve("copy.db");
        try (Database copy = Database.open(file)) {
            SettingsRepository s = new SettingsRepository(copy, CLOCK);
            s.setCounter(1, CounterRole.MAIN);
            s.put(SyncClient.SHOP_KEY, "OLDK-EYOL-DKEY-OLDK");
            s.put("printer.receipt", "Main's printer");
            s.put("shop.name", "My Shop");
            new DraftBook(copy, new com.medbilling.core.catalog.ProductRepository(copy, CLOCK),
                    new com.medbilling.core.stock.BatchRepository(copy, CLOCK), CLOCK).newDraft();
        }
        SyncClient.prepareCopy(file, CLOCK, 2, "10.0.0.5:47800", "ABCD-EFGH-JKLM-NPQR");
        try (Database copy = Database.open(file)) {
            SettingsRepository s = new SettingsRepository(copy, CLOCK);
            assertThat(s.counterRole()).isEqualTo(CounterRole.JOINED);
            assertThat(s.counterNumber()).isEqualTo(2);
            assertThat(s.get(SyncClient.MAIN_ADDRESS, "")).isEqualTo("10.0.0.5:47800");
            assertThat(s.get(SyncClient.SHOP_KEY, "")).isEqualTo("ABCD-EFGH-JKLM-NPQR");
            assertThat(s.get("printer.receipt", "none")).isEqualTo("none");
            assertThat(s.get("shop.name", "")).isEqualTo("My Shop");
            String last = Long.toString(new ChangeLog(copy).lastSeq());
            assertThat(s.get(SyncClient.PULLED_SEQ, "")).isEqualTo(last);
            assertThat(s.get(SyncClient.PUSHED_SEQ, "")).isEqualTo(last);
            int drafts = copy.<Integer>query(c -> {
                try (var st = c.createStatement(); var rs = st.executeQuery("SELECT COUNT(*) FROM drafts")) {
                    return rs.getInt(1);
                }
            });
            assertThat(drafts).isZero();
        }
    }

    @Test
    void aJoinedCounterStartsOnItsOwnCameraNotTheMainCounters() {
        Path file = dir.resolve("copy.db");
        try (Database copy = Database.open(file)) {
            SettingsRepository s = new SettingsRepository(copy, CLOCK);
            s.setCounter(1, CounterRole.MAIN);
            CameraSetting.set(s, CameraSetting.NONE);          // the main counter has no webcam
        }
        SyncClient.prepareCopy(file, CLOCK, 2, "10.0.0.5:47800", "ABCD-EFGH-JKLM-NPQR");
        try (Database copy = Database.open(file)) {
            assertThat(CameraSetting.get(new SettingsRepository(copy, CLOCK))).isZero();   // camera 1
        }
    }

    /** The status line the main counter answers a raw request with, or the read timing out. */
    private String statusFor(String request) throws IOException {
        try (java.net.Socket socket = new java.net.Socket(InetAddress.getLoopbackAddress(), server.port())) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(request.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),
                    java.nio.charset.StandardCharsets.US_ASCII)).readLine();
        }
    }

    @Test
    void aHugeRequestIsRefusedBeforeItIsRead() throws IOException {
        assertThat(statusFor("POST /sync HTTP/1.1\r\nHost: main\r\nContent-Length: 4000000000\r\n\r\n"))
                .startsWith("HTTP/1.1 413");
        String chunk = "x".repeat(4096);
        StringBuilder chunked = new StringBuilder("POST /join HTTP/1.1\r\nHost: main\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n");
        for (int i = 0; i < 40; i++) {   // 160 KB with no length given: far more than a join ever sends
            chunked.append(Integer.toHexString(chunk.length())).append("\r\n").append(chunk).append("\r\n");
        }
        chunked.append("0\r\n\r\n");
        assertThat(statusFor(chunked.toString())).startsWith("HTTP/1.1 413");
    }

    @Test
    void aSlowRequestHasATimeLimit() {
        assertThat(SyncServer.class).isNotNull();
        assertThat(System.getProperty("sun.net.httpserver.maxReqTime")).isEqualTo("30");
    }

    @Test
    void aCounterOnOtherSoftwareIsToldToUpdate() throws Exception {
        joinC2();
        com.google.gson.JsonObject older = new com.google.gson.JsonObject();   // what counters before sync 2 sent
        older.addProperty("counter", 2);
        older.addProperty("schema", main.db.schemaVersion());
        older.addProperty("after", 0);
        older.add("changes", new com.google.gson.JsonArray());
        byte[] sealed = Sealed.seal(ShopKey.derive(key), "sync",
                older.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var reply = java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest
                .newBuilder(java.net.URI.create("http://" + addr + "/sync"))
                .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(sealed)).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(reply.statusCode()).isEqualTo(409);
        assertThat(reply.body()).isEqualTo(
                "Counter software versions differ. Update every counter to the same MedBilling version.");
        assertThat(client.syncOnce().connected()).isTrue();                   // the same version still syncs
    }
}
