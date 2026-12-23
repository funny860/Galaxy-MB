package com.medbilling.core.settings;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.ChangeLog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/**
 * Settings, stored as key/value rows; a missing key takes its default. Shop-wide keys ({@code shop.*} and
 * {@code drafts.*}) are shared with the other counters; the rest (printers, display, counter) stay on this one.
 */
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
    static final String COUNTER_NUMBER = "counter.number";
    static final String COUNTER_ROLE = "counter.role";

    private static final ShopProfile DEFAULT_SHOP = ShopProfile.defaults();
    private static final Map<String, String> DEFAULTS = Map.ofEntries(
            Map.entry(SHOP_NAME, DEFAULT_SHOP.name()), Map.entry(SHOP_ADDRESS, DEFAULT_SHOP.addressLine()),
            Map.entry(SHOP_PHONE, DEFAULT_SHOP.phone()), Map.entry(SHOP_GSTIN, DEFAULT_SHOP.gstin()),
            Map.entry(SHOP_DL, DEFAULT_SHOP.drugLicence()), Map.entry(RECEIPT_PRINTER, DEFAULT_SHOP.receiptPrinter()),
            Map.entry(RECEIPT_WIDTH, Integer.toString(DEFAULT_SHOP.receiptWidth())),
            Map.entry(LABEL_PRINTER, DEFAULT_SHOP.labelPrinter()), Map.entry(DRAFT_EXPIRY, "60"),
            Map.entry(LARGE_TEXT, "false"), Map.entry(COUNTER_NUMBER, "1"),
            Map.entry(COUNTER_ROLE, CounterRole.STANDALONE.name()));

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
        return intOr(all().get(DRAFT_EXPIRY), Integer.parseInt(DEFAULTS.get(DRAFT_EXPIRY)));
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

    /** This counter's number: 1 for the main or only counter. */
    public int counterNumber() {
        return intOr(all().get(COUNTER_NUMBER), 1);
    }

    public CounterRole counterRole() {
        try {
            return CounterRole.valueOf(all().getOrDefault(COUNTER_ROLE, CounterRole.STANDALONE.name()));
        } catch (IllegalArgumentException e) {
            return CounterRole.STANDALONE;
        }
    }

    public void setCounter(int number, CounterRole role) {
        db.inTransaction(c -> {
            put(COUNTER_NUMBER, Integer.toString(number));
            put(COUNTER_ROLE, role.name());
            return null;
        });
    }

    /** The stored value, or {@code fallback} when the key is not stored. */
    public String get(String key, String fallback) {
        return all().getOrDefault(key, fallback);
    }

    /** Stores the value; a shop-wide value that changed is logged for the other counters. */
    public void put(String key, String value) {
        db.inTransaction(c -> {
            String before = valueOn(c, key);
            if (before == null) {
                before = DEFAULTS.get(key);
            }
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value")) {
                s.setString(1, key);
                s.setString(2, value);
                s.executeUpdate();
            }
            if (isShopWide(key) && !value.equals(before)) {
                ChangeLog.record(c, Timestamps.now(clock), "setting", key, ChangeLog.fields("key", key, "value", value));
            }
            return null;
        });
    }

    /** Whether every counter in the shop shares this setting. */
    public static boolean isShopWide(String key) {
        return key.startsWith("shop.") || key.startsWith("drafts.");
    }

    /** The counter number stored in the database {@code c} is connected to; 1 when none is stored. */
    public static int counterNumberOn(Connection c) throws SQLException {
        return intOr(valueOn(c, COUNTER_NUMBER), 1);
    }

    private static String valueOn(Connection c, String key) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT value FROM settings WHERE key = ?")) {
            s.setString(1, key);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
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
