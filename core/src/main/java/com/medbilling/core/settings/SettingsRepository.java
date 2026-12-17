package com.medbilling.core.settings;

import com.medbilling.core.db.Database;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/** Shop settings, stored as key/value rows; a missing key takes its default. */
public final class SettingsRepository {
    /** What to say when the open-bill time limit is not a whole number from 0 to 1440. */
    public static final String EXPIRY_RANGE = "Enter minutes from 0 to 1440 (0 keeps open bills until saved)";

    static final String SHOP_NAME = "shop.name";
    static final String SHOP_ADDRESS = "shop.address";
    static final String SHOP_PHONE = "shop.phone";
    static final String SHOP_GSTIN = "shop.gstin";
    static final String SHOP_DL = "shop.dl";
    static final String RECEIPT_PRINTER = "printer.receipt";
    static final String RECEIPT_WIDTH = "printer.receipt.width";
    static final String LABEL_PRINTER = "printer.label";
    static final String DRAFT_EXPIRY = "drafts.expiry.minutes";
    static final String LARGE_TEXT = "ui.large_text";

    private final Database db;
    private final Clock clock;

    public SettingsRepository(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public ShopProfile load() {
        Map<String, String> v = all();
        ShopProfile d = ShopProfile.defaults();
        return new ShopProfile(v.getOrDefault(SHOP_NAME, d.name()), v.getOrDefault(SHOP_ADDRESS, d.addressLine()),
                v.getOrDefault(SHOP_PHONE, d.phone()), v.getOrDefault(SHOP_GSTIN, d.gstin()),
                v.getOrDefault(SHOP_DL, d.drugLicence()), v.getOrDefault(RECEIPT_PRINTER, d.receiptPrinter()),
                intOr(v.get(RECEIPT_WIDTH), d.receiptWidth()), v.getOrDefault(LABEL_PRINTER, d.labelPrinter()));
    }

    public void save(ShopProfile shop) {
        db.inTransaction(c -> {
            put(SHOP_NAME, shop.name());
            put(SHOP_ADDRESS, shop.addressLine());
            put(SHOP_PHONE, shop.phone());
            put(SHOP_GSTIN, shop.gstin());
            put(SHOP_DL, shop.drugLicence());
            put(RECEIPT_PRINTER, shop.receiptPrinter());
            put(RECEIPT_WIDTH, Integer.toString(shop.receiptWidth()));
            put(LABEL_PRINTER, shop.labelPrinter());
            return null;
        });
    }

    /** Minutes an open bill may sit unchanged before it is removed; 0 keeps open bills until saved. */
    public int draftExpiryMinutes() {
        return intOr(all().get(DRAFT_EXPIRY), 60);
    }

    public void setDraftExpiryMinutes(int minutes) {
        if (minutes < 0 || minutes > 1440) {
            throw new IllegalArgumentException(EXPIRY_RANGE);
        }
        put(DRAFT_EXPIRY, Integer.toString(minutes));
    }

    public boolean largeText() {
        return Boolean.parseBoolean(all().getOrDefault(LARGE_TEXT, "false"));
    }

    public void setLargeText(boolean on) {
        put(LARGE_TEXT, Boolean.toString(on));
    }

    private void put(String key, String value) {
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value")) {
                s.setString(1, key);
                s.setString(2, value);
                s.executeUpdate();
            }
            return null;
        });
    }

    private Map<String, String> all() {
        return db.query(c -> {
            Map<String, String> values = new HashMap<>();
            try (PreparedStatement s = c.prepareStatement("SELECT key, value FROM settings");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    values.put(rs.getString(1), rs.getString(2));
                }
            }
            return values;
        });
    }

    private static int intOr(String text, int fallback) {
        if (text == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
