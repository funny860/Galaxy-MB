package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.sync.TestShop.DOLO_CSV;
import static com.medbilling.core.sync.TestShop.ship;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.db.Database;
import com.medbilling.core.vision.PackPhoto;
import com.medbilling.core.vision.PackPhotoRepository;
import com.medbilling.core.vision.TestImages;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Photos of packs taught on one counter are recognised on every counter. */
class PackPhotoSyncTest {
    @TempDir
    Path dir;

    private final TestShop main = new TestShop(1, CLOCK);
    private final TestShop c2 = new TestShop(2, CLOCK);
    private final BufferedImage picture = TestImages.pack("DOLO 650", "Paracetamol", "Micro Labs",
            new Color(30, 90, 170), 1);

    @AfterEach
    void close() {
        main.close();
        c2.close();
    }

    @Test
    void aPhotoTaughtOnACounterReachesTheMainCounterOnce() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        PackPhoto taught = new PackPhotoRepository(c2.db, CLOCK).save(c2.dolo().id(), picture);
        ship(c2, main);
        ship(c2, main);
        PackPhotoRepository onMain = new PackPhotoRepository(main.db, CLOCK);
        assertThat(onMain.all()).hasSize(1);
        PackPhoto arrived = onMain.all().get(0);
        assertThat(arrived.id()).isEqualTo(taught.id());
        assertThat(arrived.productId()).isEqualTo(main.dolo().id());
        assertThat(arrived.jpeg()).isEqualTo(taught.jpeg());
    }

    @Test
    void photosGoBothWaysOverTheShopNetwork() throws IOException {
        main.settings.put("shop.name", "SAI MEDICALS");
        String key = ShopKey.generate();
        main.settings.put("counter.shop_key", key);
        main.importInvoice("INV-1", DOLO_CSV);
        new PackPhotoRepository(main.db, CLOCK).save(main.dolo().id(), picture);
        SyncServer server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
        server.start(0, 0);
        try (Database c3db = Database.open(dir.resolve("c3.db"))) {
            SyncClient.join(c3db, CLOCK, "127.0.0.1:" + server.port(), ShopKey.display(key), "Counter 3");
            TestShop c3 = new TestShop(c3db, CLOCK);
            SyncClient client = new SyncClient(c3.db, c3.applier, c3.log, c3.settings, CLOCK,
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()));
            PackPhotoRepository onC3 = new PackPhotoRepository(c3.db, CLOCK);
            assertThat(onC3.all()).hasSize(1);                          // in the copy made on joining
            onC3.save(c3.dolo().id(), TestImages.scaled(picture, 0.5));
            assertThat(client.syncOnce().connected()).isTrue();
            assertThat(new PackPhotoRepository(main.db, CLOCK).countFor(main.dolo().id())).isEqualTo(2);
        } finally {
            server.stop();
        }
    }

    @Test
    void manyPhotosTaughtWhileTheMainWasOffAllGetThere() throws IOException {
        main.settings.put("shop.name", "SAI MEDICALS");
        String key = ShopKey.generate();
        main.settings.put("counter.shop_key", key);
        main.importInvoice("INV-1", DOLO_CSV);
        SyncServer server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
        server.start(0, 0);
        try (Database c3db = Database.open(dir.resolve("c3.db"))) {
            SyncClient.join(c3db, CLOCK, "127.0.0.1:" + server.port(), ShopKey.display(key), "Counter 3");
            TestShop c3 = new TestShop(c3db, CLOCK);
            SyncClient client = new SyncClient(c3.db, c3.applier, c3.log, c3.settings, CLOCK,
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()));
            byte[] jpeg = new byte[PackPhotoRepository.MAX_BYTES];            // as large as a taught photo gets
            new Random(7).nextBytes(jpeg);
            String encoded = Base64.getEncoder().encodeToString(jpeg);
            String dolo = c3.dolo().id().toString();
            c3db.inTransaction(c -> {
                for (int i = 0; i < 300; i++) {                                  // about 20 MB of photos
                    String id = UUID.randomUUID().toString();
                    ChangeLog.record(c, LocalDateTime.of(2026, 12, 17, 14, 0), "pack-photo", id,
                            ChangeLog.fields("id", id, "productId", dolo, "jpeg", encoded));
                }
                return null;
            });
            assertThat(client.syncOnce().connected()).isTrue();
            assertThat(new PackPhotoRepository(main.db, CLOCK).countFor(main.dolo().id())).isEqualTo(300);
            assertThat(client.syncOnce().connected()).isTrue();                // and the next round is fine
        } finally {
            server.stop();
        }
    }
}
