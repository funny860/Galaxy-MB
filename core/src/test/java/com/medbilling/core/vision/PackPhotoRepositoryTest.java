package com.medbilling.core.vision;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.medbilling.core.TestData;
import com.medbilling.core.db.Database;
import com.medbilling.core.sync.Change;
import com.medbilling.core.sync.ChangeLog;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PackPhotoRepositoryTest {
    private final Database db = TestData.seededDb();
    private final PackPhotoRepository photos = new PackPhotoRepository(db, CLOCK);

    @AfterEach
    void close() {
        db.close();
    }

    private static BufferedImage picture(int width, int height) {
        return TestImages.scaled(TestImages.pack("DOLO 650", "Paracetamol", "Micro Labs", new Color(30, 90, 170), 1),
                width / 640.0);
    }

    private static BufferedImage read(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    @Test
    void aLargePhotoIsKeptAsAJpegAtMost640Wide() throws IOException {
        PackPhoto saved = photos.save(DOLO.id(), picture(1600, 1000));
        BufferedImage stored = read(saved.jpeg());
        assertThat(stored.getWidth()).isEqualTo(640);
        assertThat(stored.getHeight()).isEqualTo(400);
        assertThat(saved.jpeg()[0] & 0xFF).isEqualTo(0xFF);       // JPEG starts FF D8
        assertThat(saved.jpeg()[1] & 0xFF).isEqualTo(0xD8);
        assertThat(saved.jpeg().length).isLessThanOrEqualTo(PackPhotoRepository.MAX_BYTES);
    }

    @Test
    void aSmallPhotoKeepsItsSize() throws IOException {
        PackPhoto saved = photos.save(DOLO.id(), picture(320, 200));
        assertThat(read(saved.jpeg()).getWidth()).isEqualTo(320);
    }

    @Test
    void photosAreListedWithTheirItems() {
        PackPhoto dolo = photos.save(DOLO.id(), picture(640, 400));
        photos.save(DOLO.id(), picture(500, 300));
        PackPhoto cefix = photos.save(CEFIX.id(), picture(640, 400));
        assertThat(photos.all()).extracting(PackPhoto::productId).containsExactly(DOLO.id(), DOLO.id(), CEFIX.id());
        assertThat(photos.countFor(DOLO.id())).isEqualTo(2);
        assertThat(photos.find(cefix.id()).orElseThrow().jpeg()).isEqualTo(cefix.jpeg());
        assertThat(photos.ids()).contains(dolo.id(), cefix.id());
    }

    @Test
    void savingLogsTheJpegForTheOtherCounters() {
        PackPhoto saved = photos.save(DOLO.id(), picture(640, 400));
        Change change = new ChangeLog(db).after(0, 0, 1000).stream().filter(c -> c.kind().equals("pack-photo"))
                .findFirst().orElseThrow();
        assertThat(change.entity()).isEqualTo(saved.id().toString());
        JsonObject body = JsonParser.parseString(change.body()).getAsJsonObject();
        assertThat(body.get("productId").getAsString()).isEqualTo(DOLO.id().toString());
        assertThat(Base64.getDecoder().decode(body.get("jpeg").getAsString())).isEqualTo(saved.jpeg());
    }
}
