package com.medbilling.core.vision;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Photos of packs taught at a counter, so the camera can suggest the item. Kept as JPEG at most 640 px wide and
 * shared with the other counters as change kind {@code pack-photo}, the JPEG in base64.
 */
public final class PackPhotoRepository {
    /** Widest a stored photo is; enough to recognise a pack and small enough to send to every counter. */
    public static final int MAX_WIDTH = 640;
    /** Largest stored JPEG; quality is lowered until the photo fits. */
    public static final int MAX_BYTES = 48 * 1024;

    private static final String COLUMNS = "id, product_id, jpeg, created_at";

    private final Database db;
    private final Clock clock;

    public PackPhotoRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** Stores the picture for the item and logs it for the other counters. */
    public PackPhoto save(UUID productId, BufferedImage picture) {
        byte[] jpeg = jpeg(fit(picture));
        LocalDateTime at = Timestamps.now(clock).truncatedTo(ChronoUnit.SECONDS);
        PackPhoto photo = new PackPhoto(UUID.randomUUID(), productId, jpeg, at);
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO pack_photos (" + COLUMNS + ") VALUES (?, ?, ?, ?)")) {
                s.setString(1, photo.id().toString());
                s.setString(2, productId.toString());
                s.setBytes(3, jpeg);
                s.setString(4, Timestamps.format(at));
                s.executeUpdate();
            }
            ChangeLog.record(c, at, "pack-photo", photo.id().toString(), ChangeLog.fields("id", photo.id().toString(),
                    "productId", productId.toString(), "jpeg", Base64.getEncoder().encodeToString(jpeg)));
            return null;
        });
        return photo;
    }

    /** Every photo, oldest first. */
    public List<PackPhoto> all() {
        return select("SELECT " + COLUMNS + " FROM pack_photos ORDER BY created_at, rowid", null);
    }

    /** The ids of every photo, to see which are new since the last look. */
    public List<UUID> ids() {
        return db.query(c -> {
            List<UUID> ids = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT id FROM pack_photos");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    ids.add(UUID.fromString(rs.getString(1)));
                }
            }
            return ids;
        });
    }

    public Optional<PackPhoto> find(UUID id) {
        return select("SELECT " + COLUMNS + " FROM pack_photos WHERE id = ?", id.toString()).stream().findFirst();
    }

    public int countFor(UUID productId) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM pack_photos WHERE product_id = ?")) {
                s.setString(1, productId.toString());
                try (ResultSet rs = s.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            }
        });
    }

    private List<PackPhoto> select(String sql, String param) {
        return db.query(c -> {
            List<PackPhoto> found = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(sql)) {
                if (param != null) {
                    s.setString(1, param);
                }
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        found.add(read(rs));
                    }
                }
            }
            return found;
        });
    }

    private static PackPhoto read(ResultSet rs) throws SQLException {
        return new PackPhoto(UUID.fromString(rs.getString("id")), UUID.fromString(rs.getString("product_id")),
                rs.getBytes("jpeg"), Timestamps.parse(rs.getString("created_at")));
    }

    /** The picture in RGB, scaled down to at most 640 px wide. */
    static BufferedImage fit(BufferedImage picture) {
        double scale = Math.min(1.0, (double) MAX_WIDTH / picture.getWidth());
        int w = Math.max(1, (int) Math.round(picture.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(picture.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(picture, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** JPEG at quality 0.85, lowered step by step until it fits in {@link #MAX_BYTES}. */
    static byte[] jpeg(BufferedImage rgb) {
        byte[] bytes = null;
        for (float quality = 0.85f; quality > 0.2f; quality -= 0.1f) {
            bytes = jpeg(rgb, quality);
            if (bytes.length <= MAX_BYTES) {
                return bytes;
            }
        }
        return bytes;
    }

    private static byte[] jpeg(BufferedImage rgb, float quality) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
