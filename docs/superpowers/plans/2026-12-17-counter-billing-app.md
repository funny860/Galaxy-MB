# Counter Billing App Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An offline Windows desktop app that bills an Indian medical store's customers by phone number, scan or a few typed letters, with batch, expiry, MRP, per-item discount and GST filled in, keeps the Schedule H1/X register, takes stock from CSV or Excel invoices, and lets several counters in one shop bill from the same stock.

**Architecture:** Maven multi-module project. `core` holds every rule, the SQLite storage and printing with no UI dependency, so it is fully unit-tested and reusable by the later sync service. `desktop` is a thin JavaFX layer over `core`, tested with TestFX under a virtual display. Every counter keeps a full copy of the shop's data; shared writes are also written to a change log, which counters swap through the main counter over the shop network (Tasks 20–24).

**Tech Stack:** Java 21, Maven, SQLite (sqlite-jdbc), Apache Commons CSV, Apache POI, Gson, ZXing, JavaFX 21 with Ikonli Feather icons and bundled Atkinson Hyperlegible fonts, JUnit 6, AssertJ, TestFX.

**Spec:** `docs/superpowers/specs/2026-12-17-medical-store-billing-design.md`

**Mockup:** https://claude.ai/artifact/BNT3QTFn7Y4Nje8dqAGZD5 (billing screen and the type-to-search list; the screens are built to match it)

## Global Constraints

- Java 21 (`maven.compiler.release` 21). groupId `com.medbilling`, version `0.1.0-SNAPSHOT`, modules `core` and `desktop`. Root package `com.medbilling`.
- Versions: sqlite-jdbc 3.55.0.0, commons-csv 1.14.1, zxing core and javase 3.5.4, javafx-controls 21.0.13, junit-jupiter 6.1.3, assertj-core 3.27.7, testfx-junit5 4.0.18, maven-surefire-plugin 3.7.0, maven-compiler-plugin 3.16.0, maven-shade-plugin 3.6.2, ikonli-javafx 12.4.0, ikonli-feather-pack 12.4.0, poi-ooxml 6.0.1, gson 2.15.0.
- `core` never depends on JavaFX. Nothing goes to the internet. The only network traffic is between the shop's own counters (HTTP on TCP 47800, discovery on UDP 47801), every HTTP body sealed with the shop key (Task 22), and only after the shop turns on "Let other counters join".
- Money is `Money` (whole paise in a `long`). Percentages are `int` basis points (500 = 5%). No `float`/`double` for either. Rounding is half up.
- Every "now" comes from an injected `java.time.Clock`. Tests use `TestData.CLOCK` = 2026-12-17 14:00 Asia/Kolkata (`Instant` `2026-12-17T08:30:00Z`).
- IDs are random UUIDs stored as text. Dates are stored as ISO text (`2026-12-17T14:00:00`), expiry months as `2027-08`.
- User-visible messages are exactly the strings in this plan's tests.
- A printing failure never undoes or blocks a saved bill.
- Every action works with a mouse or a touch screen: a visible button, row or field does it. A key is only ever a shortcut, and the button it stands for shows it in a `key` label.
- Colours, fonts and sizes live in `app.css` (Task 16); Java code sets style classes, never inline colours or fonts. Sizes are in `em`, so Large text scales everything. Buttons and text fields are at least 44 px (2.75em) tall.
- Words use Atkinson Hyperlegible Next; amounts, batch numbers and codes use Atkinson Hyperlegible Mono. Mono has no ₹, so amounts on screen are `MoneyLabel`s, which draw ₹ in Next.
- Commands: core tests `mvn -q -pl core test -Dtest=<Class>`; desktop tests `xvfb-run -a mvn -q -pl desktop -am verify -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false` (`verify` so core's test-jar is built first).

## Review Focus

1. **A GS1 code scanned without its separator character, batch before expiry** (`01…10DL117270831`): the batch swallows the expiry. Expected: the item is still found and billed from its earliest-expiring batch, never "unknown" and never a made-up batch. Test: Task 6 `gs1WithoutSeparatorFallsBackToProduct`.
2. **Two counters cut off from each other both sell the last strip**: both bills are kept on both counters, their numbers don't clash, stock shows below zero, and neither counter is ever stopped from billing. Test: Task 21 `lastStripSoldOnTwoCountersKeepsBothBills`.
3. **Stock changed between building the bill and saving it**: the whole bill is refused and no bill number is used up. Test: Task 10 `stockTakenAwayBeforeSavingRejectsWholeBill`.
4. **A real distributor file**: a CSV with a byte-order mark, shop details above the header row, a totals row at the bottom and `10+2` (qty + free) in one cell; an Excel file with a summary sheet in front, expiry typed as a real date, GST formatted as a percentage and a rate worked out by a formula. Expected: the items import, nothing else does. Tests: Task 7 `messyDistributorFileParses` and `excelFileWithRealDatesAndASummarySheetParses`.
5. **Bills either side of 1 April**: numbering restarts at `000001` in the new financial year. Test: Task 10 `numberingRestartsInNewFinancialYear`.

---

## File Structure

```
pom.xml                                   parent: modules, versions, plugin config
core/pom.xml                              core deps; also builds a test-jar
core/src/main/resources/db/V1__init.sql   schema
core/src/main/java/com/medbilling/core/
  db/        Database, SqlWork, DataAccessException, Sequences, Backups
  money/     Money, Percent
  catalog/   Schedule, Product, Names, ProductRepository, BarcodeRepository
  customer/  Phone, CustomerRepository
  stock/     Quantity, Expiry, Batch, BatchRepository, StockException, Allocation, BatchPicker
  search/    Fuzzy, ProductSearch
  scan/      Gs1Data, Gs1Parser, ScanResult, ScanResolver
  stockin/   PackInfo, PackParser, InvoiceRow, RowError, ParsedInvoice, InvoiceParser, InvoiceFiles,
             PreviewLine, StockInPreview, StockInService
  billing/   Prescription, BillLine, LineAmounts, GstSlab, BillTotals, BillCalculator,
             BillDraft, Bill, BillNumbers, BillService, Reservations, DraftBook
  register/  RegisterEntry, ScheduleRegister
  settings/  ShopProfile, SettingsRepository, CounterRole
  sync/      Json, Change, ChangeLog, ChangeApplier, PurchaseChange, ShopKey, Sealed, SyncException,
             WrongKeyException, SyncServer, SyncClient, SyncStatus, CounterInfo, CounterFinder, FoundMain
  print/     ReceiptFormatter, EscPos, PrinterOutput, PrintFailedException,
             StickerJob, StickerRenderer, StickerPrinter, PrintGateway, DevicePrintGateway
core/src/test/java/com/medbilling/core/   one test class per production class above, plus TestData and sync/TestShop
desktop/pom.xml
desktop/src/main/java/com/medbilling/desktop/
  Main, MedBillingApp, AppPaths, Services,            start-up and wiring
  Theme, Icons, MainView, MoneyLabel,                  look, navigation rail, amounts
  BillingPane, BillLinesTable, DiscountPicker, PrescriptionPanel, LinkCodeDialog,
  StockInPane, BillsPane, SettingsPane,
  CounterControl, CountersPane, JoinDialog, StatusText  counters: joining, sync loop, status text
desktop/src/main/resources/com/medbilling/desktop/app.css   every colour, font and size
desktop/src/main/resources/fonts/                 Atkinson Hyperlegible Next and Mono TTFs, OFL licences
desktop/src/test/java/com/medbilling/desktop/  FakePrintGateway, FakeCounterControl, one TestFX test per screen,
                                                ThemeTest, MainViewTest, AppPathsTest, StatusTextTest, ScreenshotsTest
.github/workflows/build.yml
```

---

### Task 1: Project skeleton and local database

**Files:**
- Create: `pom.xml`, `core/pom.xml`, `core/src/main/resources/db/V1__init.sql`
- Create: `core/src/main/java/com/medbilling/core/db/{Database,SqlWork,DataAccessException,Sequences}.java`
- Create: `core/src/test/java/com/medbilling/core/TestData.java`, `core/src/test/java/com/medbilling/core/db/DatabaseTest.java`
- Modify: `.gitignore` (add `target/`)

**Interfaces:**
- Produces:
  - `@FunctionalInterface interface SqlWork<T> { T run(Connection c) throws SQLException; }`
  - `class DataAccessException extends RuntimeException` (`DataAccessException(String message, Throwable cause)`)
  - `final class Database implements AutoCloseable`: `static Database open(Path file)`, `static Database inMemory()`, `<T> T inTransaction(SqlWork<T> work)`, `<T> T query(SqlWork<T> work)`, `int schemaVersion()`, `void close()`
  - `final class Sequences`: `static long next(Connection c, String name)` (first call returns 1)
  - `TestData.CLOCK` (`Clock`), `TestData.TODAY` (`LocalDate` 2026-12-17)

- [ ] **Step 1: Write the build files.** Parent `pom.xml` (packaging `pom`, module `core` only for now; `desktop` is added in Task 16) with the Global Constraints versions in `<properties>`, `dependencyManagement` for every library, and `pluginManagement` for compiler (release 21) and surefire. `core/pom.xml`: sqlite-jdbc, commons-csv, zxing core + javase; junit-jupiter and assertj-core in test scope; `maven-jar-plugin` with goal `test-jar`. Add `target/` to `.gitignore`.

- [ ] **Step 2: Write the schema** `core/src/main/resources/db/V1__init.sql`:

```sql
CREATE TABLE products (
  id TEXT PRIMARY KEY, name TEXT NOT NULL, name_key TEXT NOT NULL,
  generic_name TEXT NOT NULL DEFAULT '', manufacturer TEXT NOT NULL DEFAULT '',
  hsn TEXT NOT NULL DEFAULT '', gst_bp INTEGER NOT NULL,
  pack_size INTEGER NOT NULL CHECK (pack_size > 0), unit TEXT NOT NULL,
  schedule TEXT NOT NULL, default_discount_bp INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL, UNIQUE (name_key, pack_size));
CREATE TABLE barcodes (code TEXT PRIMARY KEY, product_id TEXT NOT NULL REFERENCES products(id));
CREATE TABLE batches (
  id TEXT PRIMARY KEY, short_code TEXT NOT NULL UNIQUE,
  product_id TEXT NOT NULL REFERENCES products(id), batch_no TEXT NOT NULL,
  expiry TEXT NOT NULL, mrp_paise INTEGER NOT NULL, purchase_rate_paise INTEGER NOT NULL,
  units_in_stock INTEGER NOT NULL, updated_at TEXT NOT NULL,
  UNIQUE (product_id, batch_no));
CREATE TABLE customers (phone TEXT PRIMARY KEY, name TEXT NOT NULL, updated_at TEXT NOT NULL);
CREATE TABLE purchases (
  id TEXT PRIMARY KEY, distributor TEXT NOT NULL, distributor_key TEXT NOT NULL,
  invoice_no TEXT NOT NULL, invoice_date TEXT NOT NULL, imported_at TEXT NOT NULL,
  UNIQUE (distributor_key, invoice_no));
CREATE TABLE purchase_lines (
  purchase_id TEXT NOT NULL REFERENCES purchases(id), row_no INTEGER NOT NULL,
  batch_id TEXT NOT NULL REFERENCES batches(id), packs INTEGER NOT NULL,
  free_packs INTEGER NOT NULL, rate_paise INTEGER NOT NULL, PRIMARY KEY (purchase_id, row_no));
CREATE TABLE bills (
  id TEXT PRIMARY KEY, bill_no TEXT NOT NULL UNIQUE, created_at TEXT NOT NULL,
  customer_phone TEXT NOT NULL DEFAULT '', customer_name TEXT NOT NULL DEFAULT '',
  patient_name TEXT NOT NULL DEFAULT '', patient_address TEXT NOT NULL DEFAULT '',
  doctor_name TEXT NOT NULL DEFAULT '', doctor_address TEXT NOT NULL DEFAULT '',
  payable_paise INTEGER NOT NULL, cancelled INTEGER NOT NULL DEFAULT 0, cancelled_at TEXT);
CREATE INDEX bills_created_at ON bills (created_at);
CREATE TABLE bill_lines (
  bill_id TEXT NOT NULL REFERENCES bills(id), line_no INTEGER NOT NULL,
  product_id TEXT NOT NULL REFERENCES products(id), batch_id TEXT NOT NULL REFERENCES batches(id),
  product_name TEXT NOT NULL, hsn TEXT NOT NULL, batch_no TEXT NOT NULL, expiry TEXT NOT NULL,
  units INTEGER NOT NULL, pack_size INTEGER NOT NULL, unit TEXT NOT NULL,
  mrp_paise INTEGER NOT NULL, gst_bp INTEGER NOT NULL, discount_bp INTEGER NOT NULL,
  schedule TEXT NOT NULL, PRIMARY KEY (bill_id, line_no));
CREATE TABLE drafts (
  id TEXT PRIMARY KEY, created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
  customer_phone TEXT NOT NULL DEFAULT '', customer_name TEXT NOT NULL DEFAULT '',
  patient_name TEXT NOT NULL DEFAULT '', patient_address TEXT NOT NULL DEFAULT '',
  doctor_name TEXT NOT NULL DEFAULT '', doctor_address TEXT NOT NULL DEFAULT '');
CREATE TABLE draft_lines (
  draft_id TEXT NOT NULL REFERENCES drafts(id) ON DELETE CASCADE, line_no INTEGER NOT NULL,
  product_id TEXT NOT NULL REFERENCES products(id), batch_id TEXT NOT NULL REFERENCES batches(id),
  units INTEGER NOT NULL, discount_bp INTEGER NOT NULL, PRIMARY KEY (draft_id, line_no));
CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE sequences (name TEXT PRIMARY KEY, next_value INTEGER NOT NULL);
CREATE TABLE changes (
  seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE, counter INTEGER NOT NULL,
  kind TEXT NOT NULL, entity TEXT NOT NULL, body TEXT NOT NULL, created_at TEXT NOT NULL);
CREATE INDEX changes_entity ON changes (kind, entity);
CREATE TABLE counters (number INTEGER PRIMARY KEY, name TEXT NOT NULL, joined_at TEXT NOT NULL, last_seen TEXT);
```

`units_in_stock` has no `>= 0` check on purpose: a counter never sells below zero itself (`removeUnits`), but a bill arriving from another counter can take a batch below zero (Task 21). `changes` and `counters` are filled from Task 20 on.

- [ ] **Step 3: Write the failing tests** `DatabaseTest` (use `@TempDir`; helpers `tableNames(db)` from `sqlite_master` and `count(db, table)`):

```java
@Test void freshFileGetsSchemaAndAllTables() {
  try (Database db = Database.open(dir.resolve("m.db"))) {
    assertThat(db.schemaVersion()).isEqualTo(1);
    assertThat(tableNames(db)).contains("products", "barcodes", "batches", "customers", "purchases",
        "purchase_lines", "bills", "bill_lines", "drafts", "draft_lines", "settings", "sequences",
        "changes", "counters");
  }
}
@Test void reopeningKeepsDataAndDoesNotRerunMigrations() {
  try (Database db = Database.open(dir.resolve("m.db"))) {
    db.inTransaction(c -> c.createStatement().executeUpdate("INSERT INTO settings VALUES ('k','v')"));
  }
  try (Database db = Database.open(dir.resolve("m.db"))) {
    assertThat(db.schemaVersion()).isEqualTo(1);
    assertThat(count(db, "settings")).isEqualTo(1);
  }
}
@Test void foreignKeysAreEnforced() {
  try (Database db = Database.inMemory()) {
    assertThatThrownBy(() -> db.inTransaction(c -> c.createStatement()
        .executeUpdate("INSERT INTO barcodes VALUES ('123','no-such-product')")))
      .isInstanceOf(DataAccessException.class);
  }
}
@Test void failedTransactionRollsBackIncludingNestedWork() {
  try (Database db = Database.inMemory()) {
    assertThatThrownBy(() -> db.inTransaction(c -> {
      c.createStatement().executeUpdate("INSERT INTO settings VALUES ('a','1')");
      db.inTransaction(c2 -> c2.createStatement().executeUpdate("INSERT INTO settings VALUES ('b','2')"));
      throw new IllegalStateException("boom");
    })).hasMessage("boom");
    assertThat(count(db, "settings")).isZero();
  }
}
@Test void sequencesStartAtOneAndAreIndependent() {
  try (Database db = Database.inMemory()) {
    assertThat(db.inTransaction(c -> Sequences.next(c, "x"))).isEqualTo(1L);
    assertThat(db.inTransaction(c -> Sequences.next(c, "x"))).isEqualTo(2L);
    assertThat(db.inTransaction(c -> Sequences.next(c, "y"))).isEqualTo(1L);
  }
}
```

- [ ] **Step 4: Run** `mvn -q -pl core test -Dtest=DatabaseTest`. Expected: compilation failure (classes missing).

- [ ] **Step 5: Implement.** `Database` holds one `Connection`. `open` creates parent folders, connects to `jdbc:sqlite:<path>`, runs `PRAGMA foreign_keys=ON`, `PRAGMA journal_mode=WAL`, `PRAGMA busy_timeout=5000`, then migrates. `inMemory` uses `jdbc:sqlite::memory:` with foreign keys on, then migrates. Migrations: a fixed list `List.of("db/V1__init.sql")`; apply each whose index (1-based) is above `PRAGMA user_version`, splitting the script on `;` at line end, inside a transaction, then set `user_version`. `inTransaction` is re-entrant (a nested call runs inside the outer one); on any exception it rolls back and rethrows, wrapping `SQLException` in `DataAccessException`. `query` runs without opening a transaction and wraps `SQLException`. Both are `synchronized` on the `Database`, because the sync thread (Task 22) shares it with the screens. `Sequences.next` inserts `(name, 1)` if missing, reads `next_value`, increments it, returns the value read.

- [ ] **Step 6: Run** the same command. Expected: 5 tests PASS.

- [ ] **Step 7: Commit**

```bash
git add pom.xml core .gitignore
git commit -m "Set up Maven build and local SQLite database with schema"
```

---

### Task 2: Money, percentages, quantities and expiry dates

**Files:**
- Create: `core/src/main/java/com/medbilling/core/money/{Money,Percent}.java`, `core/src/main/java/com/medbilling/core/stock/{Quantity,Expiry}.java`
- Test: `core/src/test/java/com/medbilling/core/money/{MoneyTest,PercentTest}.java`, `core/src/test/java/com/medbilling/core/stock/{QuantityTest,ExpiryTest}.java`

**Interfaces:**
- Produces:
  - `record Money(long paise) implements Comparable<Money>`: `static final Money ZERO`, `static Money ofPaise(long)`, `static Money parseRupees(String)`, `Money plus(Money)`, `Money minus(Money)`, `Money negate()`, `boolean isZero()`, `String toPlainString()`, `String toIndianString()`, `static long divideHalfUp(long numerator, long denominator)` (numerator ≥ 0, denominator > 0)
  - `final class Percent`: `static int parse(String)` → basis points; `static String format(int basisPoints)`
  - `final class Quantity`: `static int parseUnits(String input, int packSize)`, `static String display(int units, int packSize, String unit)`
  - `final class Expiry`: `static YearMonth parse(String)`, `static String format(YearMonth)`, `static boolean isExpired(YearMonth expiry, LocalDate today)`

- [ ] **Step 1: Write the failing tests**

```java
// MoneyTest
assertThat(Money.parseRupees("1,234.50")).isEqualTo(Money.ofPaise(123450));
assertThat(Money.parseRupees("60.4")).isEqualTo(Money.ofPaise(6040));
assertThat(Money.parseRupees("₹ 60")).isEqualTo(Money.ofPaise(6000));
assertThat(Money.parseRupees("Rs. 7")).isEqualTo(Money.ofPaise(700));
assertThatThrownBy(() -> Money.parseRupees("abc")).hasMessage("amount 'abc' not understood");
assertThatThrownBy(() -> Money.parseRupees("12.345")).hasMessage("amount '12.345' not understood");
assertThat(Money.ofPaise(12345650).toIndianString()).isEqualTo("1,23,456.50");
assertThat(Money.ofPaise(99900).toIndianString()).isEqualTo("999.00");
assertThat(Money.ofPaise(-35).toIndianString()).isEqualTo("-0.35");
assertThat(Money.ofPaise(6040).toPlainString()).isEqualTo("60.40");
assertThat(Money.ofPaise(-46).toPlainString()).isEqualTo("-0.46");
assertThat(Money.divideHalfUp(5, 2)).isEqualTo(3);
assertThat(Money.divideHalfUp(4, 3)).isEqualTo(1);
assertThat(Money.divideHalfUp(54_360_000, 10_500)).isEqualTo(5177);
// PercentTest
assertThat(Percent.parse("10")).isEqualTo(1000);
assertThat(Percent.parse("12.5%")).isEqualTo(1250);
assertThat(Percent.parse(" 0 ")).isEqualTo(0);
assertThatThrownBy(() -> Percent.parse("101")).hasMessage("Discount must be between 0% and 100%");
assertThatThrownBy(() -> Percent.parse("ten")).hasMessage("Type a discount like 10 or 12.5");
assertThat(Percent.format(500)).isEqualTo("5");
assertThat(Percent.format(1250)).isEqualTo("12.5");
assertThat(Percent.format(1800)).isEqualTo("18");
// QuantityTest
assertThat(Quantity.parseUnits("2", 10)).isEqualTo(20);
assertThat(Quantity.parseUnits("15t", 10)).isEqualTo(15);
assertThat(Quantity.parseUnits(" 15 T ", 10)).isEqualTo(15);
assertThat(Quantity.parseUnits("1", 1)).isEqualTo(1);
assertThatThrownBy(() -> Quantity.parseUnits("0", 10)).hasMessage("Quantity must be more than 0");
assertThatThrownBy(() -> Quantity.parseUnits("abc", 10)).hasMessage("Type packs (2) or loose units (15t)");
assertThat(Quantity.display(20, 10, "TAB")).isEqualTo("2x10");
assertThat(Quantity.display(15, 10, "TAB")).isEqualTo("15 TAB");
assertThat(Quantity.display(1, 1, "PCS")).isEqualTo("1 PCS");
// ExpiryTest
for (String s : List.of("08/27", "8/27", "08-2027", "AUG-27", "Aug 2027", "2027-08", "31/08/2027"))
  assertThat(Expiry.parse(s)).as(s).isEqualTo(YearMonth.of(2027, 8));
assertThatThrownBy(() -> Expiry.parse("13/27")).hasMessage("expiry '13/27' not understood");
assertThat(Expiry.format(YearMonth.of(2027, 8))).isEqualTo("08/27");
assertThat(Expiry.isExpired(YearMonth.of(2026, 11), LocalDate.of(2026, 12, 17))).isTrue();
assertThat(Expiry.isExpired(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 17))).isFalse();
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='MoneyTest,PercentTest,QuantityTest,ExpiryTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** `parseRupees` drops `₹`, `Rs.`, `Rs`, commas and spaces, then accepts at most two decimals. `Percent.parse` drops `%` and spaces, accepts up to two decimals; numbers that don't parse give the "Type a discount…" message, and values outside 0–100 give the range message. `Quantity.parseUnits` accepts `^\d{1,4}\s*t?$` case-insensitively: a bare number is packs × pack size, a `t` suffix is loose units. `Quantity.display` writes `packs x packSize` when pack size > 1 and the units divide evenly, else `units unit`. `Expiry.parse` accepts `MM/YY`, `M/YY`, `MM-YYYY`, `MMM-YY`, `MMM YYYY`, `YYYY-MM`, `DD/MM/YYYY` and `DD-MM-YYYY`; two-digit years are 20YY; anything else, or month outside 1–12, throws `IllegalArgumentException("expiry '<input>' not understood")`. `isExpired` is `expiry < YearMonth.from(today)`.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add money, percent, quantity and expiry value rules"
```

---

### Task 3: Items, barcodes and customers

**Files:**
- Create: `core/src/main/java/com/medbilling/core/catalog/{Schedule,Product,Names,ProductRepository,BarcodeRepository}.java`, `core/src/main/java/com/medbilling/core/customer/{Phone,CustomerRepository}.java`
- Modify: `core/src/test/java/com/medbilling/core/TestData.java`
- Test: `core/src/test/java/com/medbilling/core/catalog/{ScheduleTest,ProductRepositoryTest,BarcodeRepositoryTest}.java`, `core/src/test/java/com/medbilling/core/customer/CustomerRepositoryTest.java`

**Interfaces:**
- Consumes: `Database` (Task 1)
- Produces:
  - `enum Schedule { NONE, H, H1, X }`: `boolean needsPrescription()` (H, H1, X), `boolean needsRegister()` (H1, X), `boolean needsPatientAddress()` (X)
  - `record Product(UUID id, String name, String genericName, String manufacturer, String hsn, int gstBasisPoints, int packSize, String unit, Schedule schedule, int defaultDiscountBasisPoints)` with `withGenericName(String)`, `withSchedule(Schedule)`, `withDefaultDiscount(int)`
  - `final class Names`: `static String normalize(String)` (lower case, every non-letter/digit becomes a space, spaces collapsed, trimmed)
  - `ProductRepository(Database, Clock)`: `void save(Product)` (insert or update by id; sets `name_key` and `updated_at`), `Optional<Product> findById(UUID)`, `Optional<Product> findByNameAndPack(String name, int packSize)` (matches on `Names.normalize`), `List<Product> findAll()`
  - `BarcodeRepository(Database, Clock)`: `void link(String code, UUID productId)` (replaces an existing link), `Optional<UUID> findProductId(String code)`, `boolean hasCode(UUID productId)`
  - `final class Phone`: `static String normalize(String)` → 10 digits, or `""` for blank input
  - `CustomerRepository(Database, Clock)`: `Optional<String> nameFor(String phone)`, `void remember(String phone, String name)`
  - `TestData` products with fixed ids `00000000-0000-0000-0000-00000000000N`:
    `DOLO` ("DOLO 650 TAB", "Paracetamol", "Micro Labs", "30049099", 500, 10, "TAB", NONE, **1000**),
    `CEFIX` ("CEFIX 200 TAB", "Cefixime", "Acme Pharma", "30042019", 500, 10, "TAB", H1, 0),
    `COFREX` ("COFREX SYRUP 100ML", "Dextromethorphan", "Acme Pharma", "30049099", 1800, 1, "PCS", NONE, 0),
    `METHYLPHEN` ("METHYLPHEN 10 TAB", "Methylphenidate", "Acme Pharma", "30049099", 500, 10, "TAB", X, 0);
    and `static Product product(String name, String generic)` (random id, "Acme Pharma", "30049099", 500, 10, "TAB", NONE, 0)

- [ ] **Step 1: Write the failing tests**

```java
// ScheduleTest
assertThat(Schedule.H.needsPrescription()).isTrue();
assertThat(Schedule.H.needsRegister()).isFalse();
assertThat(Schedule.H1.needsRegister()).isTrue();
assertThat(Schedule.H1.needsPatientAddress()).isFalse();
assertThat(Schedule.X.needsPatientAddress()).isTrue();
// ProductRepositoryTest (in-memory db)
products.save(DOLO);
assertThat(products.findById(DOLO.id())).contains(DOLO);
assertThat(products.findByNameAndPack("Dolo-650  tab.", 10)).contains(DOLO);
assertThat(products.findByNameAndPack("DOLO 650 TAB", 15)).isEmpty();
products.save(DOLO.withGenericName("Paracetamol IP"));
assertThat(products.findAll()).extracting(Product::genericName).containsExactly("Paracetamol IP");
assertThat(Names.normalize("Dolo-650  Tab.")).isEqualTo("dolo 650 tab");
// BarcodeRepositoryTest (DOLO and CEFIX saved)
codes.link("8901234567890", DOLO.id());
assertThat(codes.findProductId("8901234567890")).contains(DOLO.id());
assertThat(codes.hasCode(DOLO.id())).isTrue();
assertThat(codes.hasCode(CEFIX.id())).isFalse();
codes.link("8901234567890", CEFIX.id());
assertThat(codes.findProductId("8901234567890")).contains(CEFIX.id());
// CustomerRepositoryTest
assertThat(Phone.normalize("98480 12345")).isEqualTo("9848012345");
assertThat(Phone.normalize("+91 98480-12345")).isEqualTo("9848012345");
assertThat(Phone.normalize("09848012345")).isEqualTo("9848012345");
assertThat(Phone.normalize("  ")).isEqualTo("");
assertThatThrownBy(() -> Phone.normalize("12345")).hasMessage("Phone number must have 10 digits");
customers.remember("9848012345", "Ravi");
customers.remember("9848012345", "Ravi Kumar");
assertThat(customers.nameFor("9848012345")).contains("Ravi Kumar");
assertThat(customers.nameFor("9000000000")).isEmpty();
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='ScheduleTest,ProductRepositoryTest,BarcodeRepositoryTest,CustomerRepositoryTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement** the types above. `Phone.normalize` removes everything but digits, then drops a leading `91` from 12 digits or a leading `0` from 11 digits; the result must be exactly 10 digits. `CustomerRepository.remember` upserts with `updated_at` from the clock.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add items, barcode links and customers by phone"
```

---

### Task 4: Batches and earliest-expiry picking

**Files:**
- Create: `core/src/main/java/com/medbilling/core/stock/{Batch,BatchRepository,StockException,Allocation,BatchPicker}.java`
- Modify: `core/src/test/java/com/medbilling/core/TestData.java`
- Test: `core/src/test/java/com/medbilling/core/stock/{BatchRepositoryTest,BatchPickerTest}.java`

**Interfaces:**
- Consumes: `Database`, `Sequences` (Task 1); `Money`, `Expiry` (Task 2); `Product` (Task 3)
- Produces:
  - `record Batch(UUID id, String shortCode, UUID productId, String batchNo, YearMonth expiry, Money mrp, Money purchaseRate, int unitsInStock)`
  - `BatchRepository(Database, Clock)`: `Batch insert(UUID productId, String batchNo, YearMonth expiry, Money mrp, Money purchaseRate, int units)` (short code `"MB"` + 7-digit value of sequence `sticker`), `Optional<Batch> findById(UUID)`, `Optional<Batch> findByShortCode(String)`, `Optional<Batch> findByProductAndBatchNo(UUID productId, String batchNo)`, `List<Batch> findByProduct(UUID productId)` (ordered by expiry), `void addUnits(UUID batchId, int units)`, `boolean removeUnits(UUID batchId, int units)` (false and unchanged if not enough), `int sellableUnits(UUID productId, LocalDate today)` (units in non-expired batches; a batch below zero counts as 0)
  - `class StockException extends RuntimeException` (`StockException(String message)`)
  - `record Allocation(Batch batch, int units)`
  - `final class BatchPicker`: `static List<Allocation> pick(List<Batch> batches, int units, Map<UUID, Integer> reserved, LocalDate today)`
  - `TestData.batch(BatchRepository repo, Product p, String batchNo, String yyyyMm, long mrpPaise, int units)` → `Batch` (purchase rate `Money.ZERO`)

- [ ] **Step 1: Write the failing tests**

```java
// BatchRepositoryTest (DOLO saved)
Batch a = batch(batches, DOLO, "A1", "2027-01", 3020, 10);
Batch b = batch(batches, DOLO, "B1", "2027-06", 3020, 10);
assertThat(a.shortCode()).isEqualTo("MB0000001");
assertThat(batches.findByShortCode("MB0000002")).contains(b);
assertThat(batches.removeUnits(a.id(), 11)).isFalse();
assertThat(batches.findById(a.id()).orElseThrow().unitsInStock()).isEqualTo(10);
assertThat(batches.removeUnits(a.id(), 4)).isTrue();
batches.addUnits(a.id(), 5);
assertThat(batches.findById(a.id()).orElseThrow().unitsInStock()).isEqualTo(11);
assertThat(batches.findByProductAndBatchNo(DOLO.id(), "B1")).contains(b);
// sellableUnitsSkipsExpired: batches 2026-11 x10, 2026-12 x5, 2027-01 x7
assertThat(batches.sellableUnits(DOLO.id(), TODAY)).isEqualTo(12);

// BatchPickerTest (records built directly; today 2026-12-17)
// B1 2027-03 x5, B2 2026-12 x10, B3 2026-11 x50 (expired)
assertThat(BatchPicker.pick(List.of(b1, b2, b3), 12, Map.of(), TODAY))
    .containsExactly(new Allocation(b2, 10), new Allocation(b1, 2));
assertThat(BatchPicker.pick(List.of(b1, b2, b3), 7, Map.of(b2.id(), 8), TODAY))
    .containsExactly(new Allocation(b2, 2), new Allocation(b1, 5));
assertThatThrownBy(() -> BatchPicker.pick(List.of(b1, b2, b3), 8, Map.of(b2.id(), 8), TODAY))
    .isInstanceOf(StockException.class).hasMessage("Only 7 units in stock");
assertThatThrownBy(() -> BatchPicker.pick(List.of(b3), 3, Map.of(), TODAY))
    .hasMessage("Only expired stock (Exp 11/26)");
assertThatThrownBy(() -> BatchPicker.pick(List.of(), 1, Map.of(), TODAY)).hasMessage("Out of stock");
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='BatchRepositoryTest,BatchPickerTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** `BatchPicker.pick`: skip expired batches and batches at or below zero; available = units in stock − reserved; take from earliest expiry first (ties: list order) until the request is met. If the available units across non-expired batches total 0: "Only expired stock (Exp MM/YY)" (latest expired expiry) when an expired batch still has units, else "Out of stock". If units fall short: "Only N units in stock". `removeUnits` is one `UPDATE … SET units_in_stock = units_in_stock - ? WHERE id = ? AND units_in_stock >= ?` and checks the row count.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add batches with sticker codes and earliest-expiry picking"
```

---

### Task 5: Item search that forgives misspellings

**Files:**
- Create: `core/src/main/java/com/medbilling/core/search/{Fuzzy,ProductSearch}.java`
- Test: `core/src/test/java/com/medbilling/core/search/{FuzzyTest,ProductSearchTest}.java`

**Interfaces:**
- Consumes: `Product`, `Names` (Task 3)
- Produces:
  - `final class Fuzzy`: `static int distance(String a, String b)` (optimal string alignment: insert, delete, substitute, swap adjacent)
  - `final class ProductSearch`: `ProductSearch(Collection<Product>)`, `void upsert(Product)`, `List<Product> search(String query, int limit)`; both methods `synchronized` (the sync thread upserts while the screen searches)

- [ ] **Step 1: Write the failing tests**

```java
// FuzzyTest
assertThat(Fuzzy.distance("paracetmol", "paracetamol")).isEqualTo(1);
assertThat(Fuzzy.distance("azitrhal", "azithral")).isEqualTo(1);
assertThat(Fuzzy.distance("dolo", "dolo")).isZero();
// ProductSearchTest
var dolo = product("DOLO 650 TAB", "Paracetamol"); var dolonex = product("DOLONEX DT TAB", "Piroxicam");
var calpol = product("CALPOL 500 TAB", "Paracetamol"); var azithral = product("AZITHRAL 500 TAB", "Azithromycin");
var azee = product("AZEE 500 TAB", "Azithromycin");
var search = new ProductSearch(List.of(dolo, dolonex, calpol, azithral, azee));
assertThat(search.search("dolo", 20)).containsExactly(dolo, dolonex);
assertThat(search.search("paracetmol", 20)).containsExactly(calpol, dolo);
assertThat(search.search("azi 500", 20)).containsExactly(azithral, azee);
assertThat(search.search("xyz", 20)).isEmpty();
assertThat(search.search("  ", 20)).isEmpty();
var renamed = new Product(dolo.id(), "DOLO 500 TAB", "Paracetamol", "", "", 500, 10, "TAB", Schedule.NONE, 0);
search.upsert(renamed);
assertThat(search.search("dolo 500", 20)).containsExactly(renamed);
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='FuzzyTest,ProductSearchTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** Split the normalized query into words. Every query word must match some word of the name or generic name, else the product is excluded. A word scores 3 when it is a prefix of a name word, 2 when a prefix of a generic word, 1 for a fuzzy match (query word of 4+ letters, distance to the whole word or to its same-length prefix ≤ 1, or ≤ 2 for 7+ letters); a word takes its best score. Add 5 when the first query word is a prefix of the first name word. Sort by score high to low, then name A–Z; cut to `limit`. `upsert` replaces by id.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add item search with prefix and misspelling matching"
```

---

### Task 6: Understanding scans

**Files:**
- Create: `core/src/main/java/com/medbilling/core/scan/{Gs1Data,Gs1Parser,ScanResult,ScanResolver}.java`
- Test: `core/src/test/java/com/medbilling/core/scan/{Gs1ParserTest,ScanResolverTest}.java`

**Interfaces:**
- Consumes: `BarcodeRepository` (Task 3), `BatchRepository` (Task 4)
- Produces:
  - `record Gs1Data(String gtin, String batchNo, YearMonth expiry)` (`batchNo`, `expiry` may be null)
  - `final class Gs1Parser`: `static Optional<Gs1Data> parse(String raw)`
  - `sealed interface ScanResult` with `record BatchHit(UUID batchId)`, `record ProductHit(UUID productId)`, `record Unknown(String code)`
  - `ScanResolver(BarcodeRepository, BatchRepository)`: `ScanResult resolve(String raw)`, `static boolean looksLikeCode(String text)`

- [ ] **Step 1: Write the failing tests**

```java
// Gs1ParserTest
String gtin = "08901234567890";
assertThat(Gs1Parser.parse("01" + gtin + "17270831" + "10DL1"))
    .contains(new Gs1Data(gtin, "DL1", YearMonth.of(2027, 8)));
assertThat(Gs1Parser.parse("01" + gtin + "10DL1\u001D17270800"))
    .contains(new Gs1Data(gtin, "DL1", YearMonth.of(2027, 8)));
assertThat(Gs1Parser.parse("(01)" + gtin + "(17)270831(10)DL1"))
    .contains(new Gs1Data(gtin, "DL1", YearMonth.of(2027, 8)));
assertThat(Gs1Parser.parse("01" + gtin + "11250101" + "17270831"))
    .contains(new Gs1Data(gtin, null, YearMonth.of(2027, 8)));
assertThat(Gs1Parser.parse("8901234567890")).isEmpty();
assertThat(Gs1Parser.parse("01ABC")).isEmpty();

// ScanResolverTest: DOLO saved, batch DL1 (sticker MB0000001), EAN "8901234567890" linked to DOLO
assertThat(resolver.resolve("MB0000001")).isEqualTo(new ScanResult.BatchHit(dl1.id()));
assertThat(resolver.resolve(" 8901234567890 \n")).isEqualTo(new ScanResult.ProductHit(DOLO.id()));
assertThat(resolver.resolve("0108901234567890" + "17270831" + "10DL1")).isEqualTo(new ScanResult.BatchHit(dl1.id()));
assertThat(resolver.resolve("]d20108901234567890" + "17270831" + "10DL1")).isEqualTo(new ScanResult.BatchHit(dl1.id()));
assertThat(resolver.resolve("0108901234567890" + "10ZZ9")).isEqualTo(new ScanResult.ProductHit(DOLO.id()));
assertThat(resolver.resolve("0109999999999999" + "10X1")).isEqualTo(new ScanResult.Unknown("09999999999999"));
assertThat(resolver.resolve("1234567890123")).isEqualTo(new ScanResult.Unknown("1234567890123"));
// gs1WithoutSeparatorFallsBackToProduct (Review Focus 1)
assertThat(resolver.resolve("0108901234567890" + "10DL1" + "17270831")).isEqualTo(new ScanResult.ProductHit(DOLO.id()));
// looksLikeCode
assertThat(ScanResolver.looksLikeCode("8901234567890")).isTrue();
assertThat(ScanResolver.looksLikeCode("MB0000001")).isTrue();
assertThat(ScanResolver.looksLikeCode("https://verify.example/q/123")).isTrue();
assertThat(ScanResolver.looksLikeCode("dolo")).isFalse();
assertThat(ScanResolver.looksLikeCode("dolo 650")).isFalse();
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='Gs1ParserTest,ScanResolverTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** `Gs1Parser`: if the text contains `(01)`, read `(AI)value` pairs. Otherwise it must start with `01` + 14 digits; walk application identifiers: `01` (14 chars), `11` (6), `17` (6, `YYMMDD`, day ignored, `00` allowed), `10` and `21` (variable, up to `\u001D` or end); stop at an unknown identifier. No GTIN → empty. `ScanResolver.resolve`: strip whitespace and a leading 3-character symbology prefix (`]` + 2 chars); `MB` + 7 digits → `BatchHit` if the short code exists, else `Unknown`. A GS1 code is looked up by GTIN, then by the GTIN without its leading `0`. If the product is found, return `BatchHit` when the batch number exists for that product, else `ProductHit`. If not found, return `Unknown(gtin)`. Other text is looked up as-is (and with a leading `0` when it is 13 digits), else `Unknown(text)`. `looksLikeCode`: no spaces, and one of: 8+ digits, `MB`+7 digits, contains `://`, 16+ characters, or a GS1 parse.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Resolve scans: shop stickers, linked barcodes and GS1 codes"
```

---

### Task 7: Reading distributor invoice files (CSV and Excel)

**Files:**
- Create: `core/src/main/java/com/medbilling/core/stockin/{PackInfo,PackParser,InvoiceRow,RowError,ParsedInvoice,InvoiceParser,InvoiceFiles}.java`
- Modify: `core/pom.xml` (add poi-ooxml)
- Test: `core/src/test/java/com/medbilling/core/stockin/{PackParserTest,InvoiceParserTest,InvoiceFilesTest}.java`

**Interfaces:**
- Consumes: `Money`, `Percent` (Task 2), `Expiry` (Task 2), `Names` (Task 3)
- Produces:
  - `record PackInfo(int packSize, String unit)`; `final class PackParser`: `static PackInfo parse(String pack, String itemName)`
  - `record InvoiceRow(int rowNumber, String name, String manufacturer, int packSize, String unit, String batchNo, YearMonth expiry, int packs, int freePacks, Money mrp, Money rate, String hsn, int gstBasisPoints)`
  - `record RowError(int rowNumber, String message)` with `String display()` → `"Row N: message"`, or just `message` when the row is 0
  - `record ParsedInvoice(List<InvoiceRow> rows, List<RowError> errors)`
  - `final class InvoiceParser`: `static ParsedInvoice parse(List<List<String>> rows)` (list index i is file row i + 1), `static ParsedInvoice parseCsv(Reader csv)`
  - `final class InvoiceFiles`: `static ParsedInvoice read(Path file)` (CSV or Excel, chosen by extension, any case)

- [ ] **Step 1: Write the failing tests**

```java
// PackParserTest
assertThat(PackParser.parse("1x10", "DOLO 650 TAB")).isEqualTo(new PackInfo(10, "TAB"));
assertThat(PackParser.parse("10'S", "CEFIX 200")).isEqualTo(new PackInfo(10, "PCS"));
assertThat(PackParser.parse("10 CAP", "NEWMOX")).isEqualTo(new PackInfo(10, "CAP"));
assertThat(PackParser.parse("100ML", "COFREX SYRUP")).isEqualTo(new PackInfo(1, "PCS"));
assertThat(PackParser.parse("15", "DOLO 650 TAB")).isEqualTo(new PackInfo(15, "TAB"));
assertThat(PackParser.parse("", "DOLO 650 TAB")).isEqualTo(new PackInfo(1, "TAB"));
assertThatThrownBy(() -> PackParser.parse("STRIP", "X")).hasMessage("pack 'STRIP' not understood");

// InvoiceParserTest (a public class) — messyDistributorFileParses (Review Focus 4). MESSY_CSV is reused by
// InvoiceFilesTest and Task 20's ChangeLogTest
public static final String MESSY_CSV = """
    \uFEFFABC Pharma Distributors,,,,,,,,,
    Invoice No: INV-1,,,,,,,,,
    ,,,,,,,,,
    Item Name,Mfr,Pack,Batch No,Exp,Qty,MRP,PTR,HSN,GST %
    DOLO 650 TAB,Micro Labs,1x10,DL1,08/27,10+2,30.20,21.50,30049099,5
    COFREX SYRUP,Acme,100ML,SY1,AUG-27,5,115.00,80.00,30049099,18
    CEFIX 200 TAB,Acme,10'S,CF1,03/2027,3,109.00,75.00,30042019,5
    TOTAL,,,,,,,,,
    """;
ParsedInvoice p = InvoiceParser.parseCsv(new StringReader(MESSY_CSV));
assertThat(p.errors()).isEmpty();
assertThat(p.rows()).hasSize(3);
assertThat(p.rows().get(0)).isEqualTo(new InvoiceRow(5, "DOLO 650 TAB", "Micro Labs", 10, "TAB", "DL1",
    YearMonth.of(2027, 8), 10, 2, Money.ofPaise(3020), Money.ofPaise(2150), "30049099", 500));
assertThat(p.rows().get(1).rowNumber()).isEqualTo(6);
assertThat(p.rows().get(1).packSize()).isEqualTo(1);
assertThat(p.rows().get(1).gstBasisPoints()).isEqualTo(1800);
assertThat(p.rows().get(2).expiry()).isEqualTo(YearMonth.of(2027, 3));

// badRowsAreReportedWithRowNumbers — CGST% + SGST% columns, no Pack column
String bad = """
    Item,Batch,Expiry,Qty,MRP,CGST%,SGST%
    DOLO 650 TAB,DL1,13/27,10,30.20,2.5,2.5
    DOLO 650 TAB,DL1,08/27,ten,30.20,2.5,2.5
    DOLO 650 TAB,DL1,08/27,10,30.20,25,25
    DOLO 650 TAB,,08/27,10,30.20,2.5,2.5
    DOLO 650 TAB,DL2,08/27,10,30.20,2.5,2.5
    """;
ParsedInvoice b = InvoiceParser.parseCsv(new StringReader(bad));
assertThat(b.errors()).extracting(RowError::display).containsExactly(
    "Row 2: expiry '13/27' not understood",
    "Row 3: quantity 'ten' not understood",
    "Row 4: GST 50% must be between 0% and 40%",
    "Row 5: batch number is missing");
assertThat(b.rows()).extracting(InvoiceRow::batchNo).containsExactly("DL2");
assertThat(b.rows().get(0).gstBasisPoints()).isEqualTo(500);

// noHeaderRow
assertThat(InvoiceParser.parseCsv(new StringReader("a,b,c\n1,2,3\n")).errors())
    .extracting(RowError::display).containsExactly(
    "Could not find the header row. Needed columns: Item name, Batch, Expiry, Qty, MRP, GST %");

// InvoiceFilesTest (@TempDir dir). Small helpers: row(sheet, index, String... cells) → Row,
// dateCell(row, col, LocalDate, format), numberCell(row, col, double, format), write(Workbook, name) → Path in dir.
// sameWorkbook(Workbook wb) fills wb with the Summary and Items sheets below and returns it.
@Test void excelFileWithRealDatesAndASummarySheetParses() throws Exception {   // Review Focus 4
  Workbook wb = new XSSFWorkbook();   // the body of sameWorkbook
  row(wb.createSheet("Summary"), 0, "Invoice total 1,234.00");
  Sheet items = wb.createSheet("Items");
  row(items, 0, "ABC Pharma Distributors");
  row(items, 3, "Item Name", "Pack", "Batch No", "Exp", "Qty", "MRP", "PTR", "GST %");
  Row r = row(items, 4, "DOLO 650 TAB", "1x10", "DL1");
  dateCell(r, 3, LocalDate.of(2027, 8, 31), "mmm-yy");   // shows Aug-27
  r.createCell(4).setCellValue("10+2");
  numberCell(r, 5, 30.2, "0.00");
  r.createCell(6).setCellFormula("20+1.5");
  numberCell(r, 7, 0.05, "0%");                          // shows 5%
  ParsedInvoice p = InvoiceFiles.read(write(wb, "inv.xlsx"));
  assertThat(p.errors()).isEmpty();
  assertThat(p.rows()).containsExactly(new InvoiceRow(5, "DOLO 650 TAB", "", 10, "TAB", "DL1",
      YearMonth.of(2027, 8), 10, 2, Money.ofPaise(3020), Money.ofPaise(2150), "", 500));
}
@Test void oldExcelFilesReadTheSame() throws Exception {
  assertThat(InvoiceFiles.read(write(sameWorkbook(new HSSFWorkbook()), "inv.xls")).rows())
      .isEqualTo(InvoiceFiles.read(write(sameWorkbook(new XSSFWorkbook()), "inv2.xlsx")).rows());
}
@Test void csvStillReadsWhateverTheCaseOfItsName() throws Exception {
  assertThat(InvoiceFiles.read(Files.writeString(dir.resolve("INV.CSV"), InvoiceParserTest.MESSY_CSV)).rows())
      .hasSize(3);
}
@Test void otherFilesAndBrokenExcelAreRefused() throws Exception {
  assertThat(InvoiceFiles.read(Files.writeString(dir.resolve("photo.jpg"), "x")).errors())
      .extracting(RowError::display).containsExactly("Choose a CSV or Excel file (.csv, .xlsx or .xls)");
  assertThat(InvoiceFiles.read(Files.writeString(dir.resolve("bad.xlsx"), "not excel")).errors())
      .extracting(RowError::display).containsExactly("This file could not be read as an Excel file");
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='PackParserTest,InvoiceParserTest,InvoiceFilesTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.**
  - `core/pom.xml`: add `org.apache.poi:poi-ooxml:6.0.1` (it brings `poi` for `.xls` too).
  - `PackParser`: blank → 1; `A x B` (x, X or *) → B; `N`, `N'S`, `N S`, `N TAB(S)`, `N CAP(S)`, `N NOS` → N; a number followed by ML, GM, G, KG, L or LTR (e.g. `100ML`, `30 GM`) → 1; otherwise `IllegalArgumentException("pack '<input>' not understood")`. Unit: `CAP` if a word of the pack or name is CAP/CAPS, `TAB` if TAB/TABS, else `PCS`.
  - Header aliases, matched on `Names.normalize(cell)` with spaces removed. name: itemname, item, product, productname, description, itemdescription, particulars. manufacturer: mfr, mfg, mfgr, company, manufacturer. pack: pack, packing, packsize, pkg. batch: batch, batchno, batchnumber, bno. expiry: exp, expiry, expdate, expirydate. qty: qty, quantity, billedqty. free: free, freeqty, fqty, sch, scheme. mrp: mrp. rate: rate, ptr, purchaserate, prate. hsn: hsn, hsncode, hsnsac. gst: gst, gstpercent, gstrate, tax, taxpercent, igst, igstpercent. cgst: cgst, cgstpercent. sgst: sgst, sgstpercent.
  - Header row: the first of the first 30 rows with name, batch, expiry, qty, mrp and either gst or both cgst and sgst; else the single "Could not find the header row…" error at row 0. Strip a leading `\uFEFF` from any cell.
  - Rows after the header: skip if the name is blank or both batch and expiry are blank. Row number = list index + 1 (`parseCsv` turns each `CSVRecord` into one list, so it equals `getRecordNumber()`). Qty `A+B` means packs A and free B. Numbers may have commas. GST % = gst column, else cgst + sgst; a trailing `%` is allowed; it must parse (`GST '<x>' not understood`) and be 0–40 (`GST <n>% must be between 0% and 40%`, n via `Percent.format`). Other messages: `quantity '<x>' not understood`, `MRP '<x>' not understood`, `rate '<x>' not understood`, `batch number is missing`, `quantity must be more than 0` (packs + free = 0), `MRP must be more than 0`, plus the pack and expiry messages above. Missing optional columns become `""`, 0 or `Money.ZERO`. Each row reports only its first error.
  - `InvoiceFiles.read`: `.csv` → `parseCsv` (UTF-8). `.xlsx` or `.xls` → `WorkbookFactory.create`; for each sheet that isn't hidden, in order, turn it into rows and `parse` them; return the first result that isn't the header-row error (or that error if every sheet gives it). Rows run from 0 to `getLastRowNum()`, a missing row is an empty list, and cells run up to `getLastCellNum() - 1` with missing cells as `""`, so row numbers match what the shop sees in Excel. A cell's text is what Excel shows: `DataFormatter.formatCellValue(cell, formulaEvaluator)`, except that a date-formatted number (`DateUtil.isCellDateFormatted`) becomes `dd/MM/yyyy`, which `Expiry.parse` accepts. Any other extension: `Choose a CSV or Excel file (.csv, .xlsx or .xls)`. `EncryptedDocumentException`: `This Excel file has a password. Save a copy without the password and try again.` Any other failure to open: `This file could not be read as an Excel file`. These are row-0 errors. Before the first Excel read, set the system property `log4j2.loggerContextFactory` to `org.apache.logging.log4j.simple.SimpleLoggerContextFactory` if it isn't set, so POI doesn't print a logging warning.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/pom.xml core/src
git commit -m "Read distributor invoices from CSV and Excel with row-level errors"
```

---

### Task 8: Stock-in preview and import

**Files:**
- Create: `core/src/main/java/com/medbilling/core/stockin/{PreviewLine,StockInPreview,StockInService}.java`
- Test: `core/src/test/java/com/medbilling/core/stockin/StockInServiceTest.java`

**Interfaces:**
- Consumes: `Database`, `Sequences` (Task 1); `Names`, `ProductRepository`, `Product` (Task 3); `BatchRepository`, `Batch` (Task 4); `ProductSearch` (Task 5); `ParsedInvoice`, `InvoiceRow`, `RowError` (Task 7)
- Produces:
  - `record PreviewLine(InvoiceRow row, Product product, boolean newProduct, Batch existingBatch)` (`existingBatch` may be null)
  - `final class StockInPreview`: `String distributor()`, `String invoiceNo()`, `LocalDate invoiceDate()`, `List<PreviewLine> lines()`, `List<RowError> errors()`, `boolean canImport()` (no errors and at least one line), `void replaceProduct(Product edited)`
  - `StockInService(Database, ProductRepository, BatchRepository, ProductSearch, Clock)`: `StockInPreview preview(String distributor, String invoiceNo, LocalDate invoiceDate, ParsedInvoice parsed)`, `List<Batch> commit(StockInPreview preview)`

- [ ] **Step 1: Write the failing tests** (in-memory db; `parsed` = the Task 7 messy CSV parsed; DOLO saved with batch DL1 2027-08, 3020 paise, 20 units; helper `row(n, name, pack, batch, "2027-05", packs, mrpPaise)`):

```java
@Test void previewMatchesKnownItemsAndBatches() {
  var pv = service.preview("ABC Pharma", "INV-1", TODAY, parsed);
  assertThat(pv.errors()).isEmpty();
  assertThat(pv.lines()).extracting(l -> l.product().name(), PreviewLine::newProduct, l -> l.existingBatch() != null)
      .containsExactly(tuple("DOLO 650 TAB", false, true), tuple("COFREX SYRUP", true, false), tuple("CEFIX 200 TAB", true, false));
}
@Test void commitAddsStockCreatesItemsAndMakesThemSearchable() {
  var pv = service.preview("ABC Pharma", "INV-1", TODAY, parsed);
  Product cefix = pv.lines().get(2).product();
  pv.replaceProduct(cefix.withGenericName("Cefixime").withSchedule(Schedule.H1).withDefaultDiscount(500));
  List<Batch> touched = service.commit(pv);
  assertThat(touched).extracting(Batch::batchNo, Batch::unitsInStock)
      .containsExactly(tuple("DL1", 140), tuple("SY1", 5), tuple("CF1", 30));
  assertThat(products.findByNameAndPack("CEFIX 200 TAB", 10).orElseThrow())
      .extracting(Product::schedule, Product::defaultDiscountBasisPoints).containsExactly(Schedule.H1, 500);
  assertThat(search.search("cofrex", 5)).extracting(Product::name).containsExactly("COFREX SYRUP");
}
@Test void sameInvoiceCannotBeImportedTwice() {
  service.commit(service.preview("ABC Pharma", "INV-1", TODAY, parsed));
  assertThat(service.preview("abc pharma ", "inv-1", TODAY, parsed).errors()).extracting(RowError::display)
      .containsExactly("Invoice INV-1 from ABC Pharma was already imported on 17-12-2026");
}
@Test void batchWithDifferentMrpIsAnError() {   // DL1 is in stock at MRP 30.20
  var pv = service.preview("ABC Pharma", "INV-2", TODAY,
      new ParsedInvoice(List.of(row(5, "DOLO 650 TAB", 10, "DL1", "2027-08", 1, 3200)), List.of()));
  assertThat(pv.errors()).extracting(RowError::display).containsExactly(
      "Row 5: batch DL1 is already in stock with MRP 30.20 and Exp 08/27; this invoice says MRP 32.00 and Exp 08/27");
}
@Test void sameNewItemOnTwoRowsBecomesOneItem() {
  var pv = service.preview("ABC Pharma", "INV-3", TODAY, new ParsedInvoice(List.of(
      row(2, "NEWMOX 500 CAP", 10, "NX1", "2027-05", 1, 9550), row(3, "NEWMOX 500 CAP", 10, "NX2", "2027-06", 1, 9550)), List.of()));
  assertThat(pv.lines().get(0).product().id()).isEqualTo(pv.lines().get(1).product().id());
  service.commit(pv);
  assertThat(products.findAll()).extracting(Product::name).containsOnlyOnce("NEWMOX 500 CAP");
}
@Test void existingItemOnlyTakesADiscountChange() {
  var pv = service.preview("ABC Pharma", "INV-4", TODAY, parsed);
  assertThatThrownBy(() -> pv.replaceProduct(DOLO.withSchedule(Schedule.H)))
      .hasMessage("Only the discount can be changed for an existing item");
  pv.replaceProduct(DOLO.withDefaultDiscount(1500));
  service.commit(pv);
  assertThat(products.findById(DOLO.id()).orElseThrow().defaultDiscountBasisPoints()).isEqualTo(1500);
}
@Test void missingDetailsAndErrorsBlockImport() {
  var pv = service.preview(" ", "", TODAY, new ParsedInvoice(List.of(), List.of()));
  assertThat(pv.errors()).extracting(RowError::display)
      .containsExactly("Enter the distributor name", "Enter the invoice number", "No items found in the file");
  assertThat(pv.canImport()).isFalse();
  assertThatThrownBy(() -> service.commit(pv)).hasMessage("Fix the errors before importing");
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest=StockInServiceTest`. Expected: compilation failure.

- [ ] **Step 3: Implement.** Preview errors come first: distributor, invoice number, "already imported" (found by `Names.normalize(distributor)` and the upper-cased trimmed invoice number; the message uses the stored purchase's distributor name, invoice number and `imported_at` date as `dd-MM-yyyy`), then the parser's errors, then batch mismatches. Items match on name + pack size via `findByNameAndPack`; unmatched rows share one new `Product` per normalized name + pack within the preview (generic `""`, schedule `NONE`, discount 0, HSN/GST/unit/manufacturer from the row). `replaceProduct` updates every line holding that product id. For an existing item, only `defaultDiscountBasisPoints` may differ. `commit`, in one transaction: insert the purchase (distributor and normalized key, invoice no upper-cased, `imported_at` from the clock); save new and edited products; for each row find or insert the batch (mrp, rate, expiry from the row; insert with 0 units), add `(packs + free) × packSize` units and insert the purchase line. After the commit, `upsert` new products into the search. Return the touched batches as they now stand, de-duplicated, in row order.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add stock-in preview and all-or-nothing import"
```

---

### Task 9: Bill drafts and bill maths

**Files:**
- Create: `core/src/main/java/com/medbilling/core/billing/{Prescription,BillLine,LineAmounts,GstSlab,BillTotals,BillCalculator,BillDraft}.java`
- Test: `core/src/test/java/com/medbilling/core/billing/{BillCalculatorTest,BillDraftTest}.java`

**Interfaces:**
- Consumes: `Money`, `Percent` (Task 2); `Product`, `Schedule` (Task 3); `Phone` (Task 3); `Batch`, `BatchRepository`, `BatchPicker`, `StockException`, `Expiry` (Tasks 2, 4)
- Produces:
  - `record Prescription(String patientName, String patientAddress, String doctorName, String doctorAddress)`; `static final Prescription NONE` (all `""`)
  - `record BillLine(UUID productId, UUID batchId, String productName, String hsn, String batchNo, YearMonth expiry, int units, int packSize, String unit, Money mrp, int gstBasisPoints, int discountBasisPoints, Schedule schedule)`; `static BillLine of(Product, Batch, int units)` (discount = product default); `withUnits(int)`, `withDiscount(int)`
  - `record LineAmounts(Money gross, Money discount, Money net, Money taxable, Money cgst, Money sgst)`
  - `record GstSlab(int gstBasisPoints, Money taxable, Money cgst, Money sgst)`
  - `record BillTotals(List<LineAmounts> lines, Money gross, Money discount, Money net, Money roundOff, Money payable, List<GstSlab> gstSlabs)`
  - `final class BillCalculator`: `static BillTotals calculate(List<BillLine> lines)`
  - `final class BillDraft`: `BillDraft(BatchRepository, Clock)`; `void addProduct(Product, int units)`, `void addBatch(Product, Batch, int units)`, `void setUnits(int index, int units)`, `void setLineDiscount(int index, int basisPoints)`, `void setAllDiscounts(int basisPoints)`, `void removeLine(int index)`, `void setCustomer(String phone, String name)` (phone via `Phone.normalize`), `String customerPhone()`, `String customerName()`, `void setPrescription(Prescription)`, `Prescription prescription()`, `List<BillLine> lines()`, `BillTotals totals()`, `boolean needsRegisterDetails()`, `List<String> missingPrescriptionFields()`, `boolean isEmpty()`, `void clear()`

- [ ] **Step 1: Write the failing tests**

```java
// BillCalculatorTest — helper line(name, mrpPaise, packSize, units, gstBp, discountBp)
var dolo = line("DOLO 650 TAB", 3020, 10, 20, 500, 1000);
var azi = line("AZITHRAL 500 TAB", 23700, 3, 1, 500, 1000);
var syrup = line("COFREX SYRUP 100ML", 11500, 1, 1, 1800, 1000);
BillTotals t = BillCalculator.calculate(List.of(dolo, azi, syrup));
assertThat(t.lines()).containsExactly(
    new LineAmounts(p(6040), p(604), p(5436), p(5177), p(129), p(130)),
    new LineAmounts(p(7900), p(790), p(7110), p(6771), p(169), p(170)),
    new LineAmounts(p(11500), p(1150), p(10350), p(8771), p(789), p(790)));
assertThat(List.of(t.gross(), t.discount(), t.net(), t.roundOff(), t.payable()))
    .containsExactly(p(25440), p(2544), p(22896), p(4), p(22900));
assertThat(t.gstSlabs()).containsExactly(
    new GstSlab(500, p(11948), p(298), p(300)), new GstSlab(1800, p(8771), p(789), p(790)));
// rounding: 30.20 → 30.00, 125.50 → 126.00
assertThat(BillCalculator.calculate(List.of(line("A", 3020, 10, 10, 500, 0))).roundOff()).isEqualTo(p(-20));
assertThat(BillCalculator.calculate(List.of(line("B", 12550, 1, 1, 500, 0))).payable()).isEqualTo(p(12600));

// BillDraftTest — DOLO saved (default discount 10%); E1 2027-01 x15, L1 2027-06 x100
@Test void repeatedAddsFillEarliestBatchThenSpill() {   // Review Focus 2
  draft.addProduct(DOLO, 10);
  draft.addProduct(DOLO, 10);
  assertThat(draft.lines()).extracting(BillLine::batchNo, BillLine::units, BillLine::discountBasisPoints)
      .containsExactly(tuple("E1", 15, 1000), tuple("L1", 5, 1000));
  assertThatThrownBy(() -> draft.addProduct(DOLO, 200)).hasMessage("Only 95 units in stock");
}
@Test void scanningASpecificBatchMergesIntoItsLine() {
  draft.addProduct(DOLO, 20);
  draft.addBatch(DOLO, late, 10);
  assertThat(draft.lines()).extracting(BillLine::batchNo, BillLine::units).containsExactly(tuple("E1", 15), tuple("L1", 15));
}
@Test void cannotSetMoreThanTheBatchHolds() {
  draft.addProduct(DOLO, 10);
  assertThatThrownBy(() -> draft.setUnits(0, 20)).isInstanceOf(StockException.class).hasMessage("Only 15 units in stock");
  assertThat(draft.lines().get(0).units()).isEqualTo(10);
}
@Test void expiredBatchIsRefused() {
  Batch old = batch(batches, DOLO, "OLD", "2026-11", 3020, 10);
  assertThatThrownBy(() -> draft.addBatch(DOLO, old, 10)).hasMessage("Batch OLD expired (Exp 11/26)");
}
@Test void discountsPerLineAndForAll() {
  draft.addProduct(DOLO, 20);
  draft.setLineDiscount(1, 0);
  assertThat(draft.lines()).extracting(BillLine::discountBasisPoints).containsExactly(1000, 0);
  draft.setAllDiscounts(500);
  assertThat(draft.lines()).extracting(BillLine::discountBasisPoints).containsExactly(500, 500);
  assertThatThrownBy(() -> draft.setAllDiscounts(10001)).hasMessage("Discount must be between 0% and 100%");
}
@Test void registerDrugsNeedPrescriptionDetails() {
  products.save(CEFIX); batch(batches, CEFIX, "CF1", "2027-03", 10900, 50);
  draft.addProduct(CEFIX, 10);
  assertThat(draft.needsRegisterDetails()).isTrue();
  assertThat(draft.missingPrescriptionFields()).containsExactly("patient name", "doctor name", "doctor address");
  draft.setPrescription(new Prescription("Ravi Kumar", "", "Dr. Rao", "MG Road, Hyderabad"));
  assertThat(draft.missingPrescriptionFields()).isEmpty();
}
@Test void scheduleXAlsoNeedsPatientAddress() {
  products.save(METHYLPHEN); batch(batches, METHYLPHEN, "MP1", "2027-05", 5000, 30);
  draft.addProduct(METHYLPHEN, 10);
  assertThat(draft.missingPrescriptionFields())
      .containsExactly("patient name", "patient address", "doctor name", "doctor address");
}
@Test void customerPhoneIsNormalizedAndClearResets() {
  draft.setCustomer("+91 98480 12345", "Ravi");
  assertThat(draft.customerPhone()).isEqualTo("9848012345");
  draft.addProduct(DOLO, 10);
  draft.clear();
  assertThat(draft.isEmpty()).isTrue();
  assertThat(draft.customerPhone()).isEmpty();
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='BillCalculatorTest,BillDraftTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** Per line, all half-up: `gross = mrp × units ÷ packSize`; `discount = gross × discountBp ÷ 10000`; `net = gross − discount`; `taxable = net × 10000 ÷ (10000 + gstBp)`; `gst = net − taxable`; `cgst = gst ÷ 2` (floor), `sgst = gst − cgst`. Bill: sums of lines; `payable` = net rounded half up to whole rupees; `roundOff = payable − net`; GST slabs sum line values per rate, ordered by rate. `BillDraft.addProduct` reserves the units already on lines per batch, calls `BatchPicker.pick` on `batches.findByProduct`, and adds each allocation to the line holding that batch (merging) or as a new `BillLine.of`. `addBatch` checks expiry ("Batch B expired (Exp MM/YY)") and available units (stock − units on the bill) and merges the same way. `setUnits` checks against the batch's stock minus other lines of that batch. Discounts go through the same 0–10000 check and message as `Percent.parse`. `missingPrescriptionFields` lists, in order, patient name, patient address (only if some line's schedule needs it), doctor name and doctor address, for blank fields when `needsRegisterDetails()`.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add bill drafts with per-line discounts and GST maths"
```

---

### Task 10: Saving, numbering and cancelling bills

**Files:**
- Create: `core/src/main/java/com/medbilling/core/billing/{Bill,BillNumbers,BillService}.java`
- Test: `core/src/test/java/com/medbilling/core/billing/{BillNumbersTest,BillServiceTest}.java`

**Interfaces:**
- Consumes: `Database`, `Sequences` (Task 1); `CustomerRepository` (Task 3); `BatchRepository`, `StockException` (Task 4); `BillDraft`, `BillLine`, `BillCalculator`, `BillTotals`, `Prescription` (Task 9)
- Produces:
  - `record Bill(UUID id, String billNo, LocalDateTime createdAt, String customerPhone, String customerName, Prescription prescription, List<BillLine> lines, BillTotals totals, boolean cancelled)`
  - `final class BillNumbers`: `static String financialYear(LocalDate)` → `"26-27"`, `static String format(String fy, long sequence)` → `"26-27/000001"`
  - `BillService(Database, BatchRepository, CustomerRepository, Clock)`: `Bill finalizeBill(BillDraft)`, `void cancel(String billNo)`, `Optional<Bill> findByNumber(String)`, `List<Bill> billsOn(LocalDate)`

- [ ] **Step 1: Write the failing tests** (DOLO saved; B1 2027-08 3020 paise x30; `draft()` = `new BillDraft(batches, CLOCK)`):

```java
// BillNumbersTest
assertThat(BillNumbers.financialYear(LocalDate.of(2026, 12, 17))).isEqualTo("26-27");
assertThat(BillNumbers.financialYear(LocalDate.of(2027, 3, 31))).isEqualTo("26-27");
assertThat(BillNumbers.financialYear(LocalDate.of(2027, 4, 1))).isEqualTo("27-28");
assertThat(BillNumbers.format("26-27", 1)).isEqualTo("26-27/000001");

// BillServiceTest
@Test void savesBillDecrementsStockRemembersCustomerAndNumbersFromOne() {
  BillDraft d = draft(); d.setCustomer("9848012345", "Ravi Kumar"); d.addProduct(DOLO, 20);
  Bill bill = bills.finalizeBill(d);
  assertThat(bill.billNo()).isEqualTo("26-27/000001");
  assertThat(bill.createdAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
  assertThat(bill.totals().payable()).isEqualTo(Money.ofPaise(5400));
  assertThat(batches.findById(b1.id()).orElseThrow().unitsInStock()).isEqualTo(10);
  assertThat(customers.nameFor("9848012345")).contains("Ravi Kumar");
  assertThat(bills.findByNumber("26-27/000001").orElseThrow().lines()).isEqualTo(bill.lines());
  BillDraft d2 = draft(); d2.addProduct(DOLO, 10);
  assertThat(bills.finalizeBill(d2).billNo()).isEqualTo("26-27/000002");
}
@Test void emptyBillIsRefused() {
  assertThatThrownBy(() -> bills.finalizeBill(draft())).hasMessage("Bill is empty");
}
@Test void registerDrugWithoutDetailsIsRefused() {
  products.save(CEFIX); batch(batches, CEFIX, "CF1", "2027-03", 10900, 50);
  BillDraft d = draft(); d.addProduct(CEFIX, 10);
  assertThatThrownBy(() -> bills.finalizeBill(d)).hasMessage("Missing: patient name, doctor name, doctor address");
}
@Test void stockTakenAwayBeforeSavingRejectsWholeBill() {   // Review Focus 3
  BillDraft d = draft(); d.addProduct(DOLO, 20);
  batches.removeUnits(b1.id(), 15);
  assertThatThrownBy(() -> bills.finalizeBill(d)).isInstanceOf(StockException.class)
      .hasMessage("Only 15 units of DOLO 650 TAB batch B1 left");
  assertThat(bills.billsOn(TODAY)).isEmpty();
  BillDraft d2 = draft(); d2.addProduct(DOLO, 10);
  assertThat(bills.finalizeBill(d2).billNo()).isEqualTo("26-27/000001");
}
@Test void numberingRestartsInNewFinancialYear() {   // Review Focus 5
  Clock march31 = Clock.fixed(Instant.parse("2027-03-31T18:00:00Z"), ZoneId.of("Asia/Kolkata")); // 23:30
  Clock april1 = Clock.fixed(Instant.parse("2027-03-31T18:40:00Z"), ZoneId.of("Asia/Kolkata"));  // 00:10
  BillDraft d1 = new BillDraft(batches, march31); d1.addProduct(DOLO, 10);
  BillDraft d2 = new BillDraft(batches, april1); d2.addProduct(DOLO, 10);
  assertThat(new BillService(db, batches, customers, march31).finalizeBill(d1).billNo()).isEqualTo("26-27/000001");
  assertThat(new BillService(db, batches, customers, april1).finalizeBill(d2).billNo()).isEqualTo("27-28/000001");
}
@Test void cancelRestoresStockAndKeepsNumber() {
  BillDraft d = draft(); d.addProduct(DOLO, 20); bills.finalizeBill(d);
  bills.cancel("26-27/000001");
  assertThat(batches.findById(b1.id()).orElseThrow().unitsInStock()).isEqualTo(30);
  assertThat(bills.findByNumber("26-27/000001").orElseThrow().cancelled()).isTrue();
  assertThatThrownBy(() -> bills.cancel("26-27/000001")).hasMessage("Bill 26-27/000001 is already cancelled");
  assertThatThrownBy(() -> bills.cancel("26-27/999999")).hasMessage("No bill 26-27/999999");
}
@Test void billsOnListsTheDaysBillsInNumberOrder() {
  for (int i = 0; i < 2; i++) { BillDraft d = draft(); d.addProduct(DOLO, 10); bills.finalizeBill(d); }
  assertThat(bills.billsOn(TODAY)).extracting(Bill::billNo).containsExactly("26-27/000001", "26-27/000002");
  assertThat(bills.billsOn(TODAY.plusDays(1))).isEmpty();
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='BillNumbersTest,BillServiceTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** `finalizeBill` checks "Bill is empty", then `"Missing: " + String.join(", ", missingPrescriptionFields())`. Then, in one transaction: `removeUnits` for each line, and on failure throw `StockException("Only N units of <name> batch <no> left")` with the current stock (the whole transaction rolls back, sequence included); take `Sequences.next(c, "bill:" + fy)`; insert the bill and its lines; `customers.remember` when a phone is set. `createdAt` = `LocalDateTime.now(clock)` truncated to seconds. Bills read back rebuild `totals` with `BillCalculator`. `cancel` checks existence and state, adds each line's units back, and sets `cancelled = 1`, `cancelled_at`.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Save bills atomically with financial-year numbering and cancel"
```

---

### Task 11: Open bills side by side

**Files:**
- Create: `core/src/main/java/com/medbilling/core/billing/{Reservations,DraftBook}.java`
- Modify: `core/src/main/java/com/medbilling/core/billing/{BillDraft,BillService}.java`, `core/src/test/java/com/medbilling/core/TestData.java` (add `MutableClock`)
- Test: `core/src/test/java/com/medbilling/core/billing/DraftBookTest.java`; add one test to `BillServiceTest`

**Interfaces:**
- Consumes: `Database` (Task 1); `ProductRepository` (Task 3); `BatchRepository`, `StockException` (Task 4); `BillDraft`, `BillLine` (Task 9); `BillService` (Task 10)
- Produces:
  - `@FunctionalInterface interface Reservations { Map<UUID, Integer> heldByOthers(UUID draftId); Reservations NONE = id -> Map.of(); }` (units per batch on every other open bill)
  - `BillDraft` gains `BillDraft(UUID id, LocalDateTime createdAt, BatchRepository, Reservations, Clock)`; the Task 9 constructor now means a random id, `LocalDateTime.now(clock)` truncated to seconds, and `Reservations.NONE`. Also `UUID id()`, `LocalDateTime createdAt()`, `LocalDateTime updatedAt()` (time of the last change; starts at `createdAt`), `String label()` (customer name, else phone, else `Walk-in`), `void setOnChange(Runnable)` (run after every change)
  - `final class DraftBook implements Reservations`: `DraftBook(Database, ProductRepository, BatchRepository, Clock)` (loads stored open bills, oldest first), `List<BillDraft> open()`, `BillDraft newDraft()`, `void close(BillDraft)` (removes it from the list and the disk; calling it twice is harmless), `List<BillDraft> removeIdle(Duration maxIdle)` (closes every open bill unchanged for `maxIdle` or longer and returns them; `Duration.ZERO` removes none)
  - `TestData.MutableClock extends Clock`: `MutableClock(Clock start)`, `void advance(Duration)` (same zone as `start`)
  - `BillService.finalizeBill` refuses expired batches and deletes the bill's stored draft in the same transaction

- [ ] **Step 1: Write the failing tests** (in-memory db; DOLO saved with default discount 10%; B1 2027-08 3020 paise x15; `book = new DraftBook(db, products, batches, CLOCK)`):

```java
@Test void openBillsShareStock() {
  BillDraft a = book.newDraft(); a.addProduct(DOLO, 10);
  BillDraft b = book.newDraft();
  assertThatThrownBy(() -> b.addProduct(DOLO, 10)).hasMessage("Only 5 units in stock (10 on other open bills)");
  b.addProduct(DOLO, 5);
  assertThatThrownBy(() -> a.setUnits(0, 15)).hasMessage("Only 10 units in stock (5 on other open bills)");
  assertThatThrownBy(() -> book.newDraft().addProduct(DOLO, 1)).hasMessage("Out of stock (15 on other open bills)");
}
@Test void openBillsSurviveARestartButEmptyOnesAreNotKept() {
  BillDraft a = book.newDraft();
  a.setCustomer("9848012345", "Ravi Kumar");
  a.addProduct(DOLO, 10);
  a.setLineDiscount(0, 500);
  book.newDraft();                                   // empty: never stored
  DraftBook reopened = new DraftBook(db, products, batches, CLOCK);
  assertThat(reopened.open()).hasSize(1);
  BillDraft r = reopened.open().get(0);
  assertThat(List.of(r.id(), r.customerPhone(), r.customerName())).containsExactly(a.id(), "9848012345", "Ravi Kumar");
  assertThat(r.lines()).isEqualTo(a.lines());
  assertThat(r.createdAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
}
@Test void savingABillRemovesItsStoredDraft() {
  BillDraft a = book.newDraft(); a.addProduct(DOLO, 10);
  new BillService(db, batches, customers, CLOCK).finalizeBill(a);
  assertThat(new DraftBook(db, products, batches, CLOCK).open()).isEmpty();
  book.close(a);
  assertThat(book.open()).isEmpty();
}
@Test void discardedBillIsGoneAfterRestart() {
  BillDraft a = book.newDraft(); a.addProduct(DOLO, 10);
  book.close(a);
  assertThat(new DraftBook(db, products, batches, CLOCK).open()).isEmpty();
  assertThatCode(() -> book.close(a)).doesNotThrowAnyException();
}
@Test void labelsNameThenPhoneThenWalkIn() {
  BillDraft d = book.newDraft();
  assertThat(d.label()).isEqualTo("Walk-in");
  d.setCustomer("9848012345", "");
  assertThat(d.label()).isEqualTo("9848012345");
  d.setCustomer("9848012345", "Ravi Kumar");
  assertThat(d.label()).isEqualTo("Ravi Kumar");
}
@Test void billsUntouchedForTheLimitAreRemoved() {
  var clock = new MutableClock(CLOCK);
  var book = new DraftBook(db, products, batches, clock);
  BillDraft old = book.newDraft(); old.addProduct(DOLO, 10);
  clock.advance(Duration.ofMinutes(30));
  BillDraft recent = book.newDraft(); recent.addProduct(DOLO, 5);
  clock.advance(Duration.ofMinutes(31));                     // old: 61 min unchanged, recent: 31
  assertThat(book.removeIdle(Duration.ofMinutes(60))).containsExactly(old);
  assertThat(book.open()).containsExactly(recent);
  assertThat(new DraftBook(db, products, batches, clock).open()).extracting(BillDraft::id).containsExactly(recent.id());
  recent.addProduct(DOLO, 10);                               // the 10 units old held are free again
  assertThat(book.removeIdle(Duration.ZERO)).isEmpty();      // 0 = keep until saved or discarded
}
@Test void anyChangeRestartsTheIdleTime() {
  var clock = new MutableClock(CLOCK);
  var book = new DraftBook(db, products, batches, clock);
  BillDraft a = book.newDraft(); a.addProduct(DOLO, 10);
  clock.advance(Duration.ofMinutes(50));
  a.setLineDiscount(0, 0);
  clock.advance(Duration.ofMinutes(50));
  assertThat(book.removeIdle(Duration.ofMinutes(60))).isEmpty();
  assertThat(a.updatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 50));
}
// BillServiceTest
@Test void batchThatExpiredWhileOnHoldIsRefused() {
  Clock nov30 = Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneId.of("Asia/Kolkata"));
  Batch e1 = batch(batches, DOLO, "E1", "2026-11", 3020, 10);
  BillDraft d = new BillDraft(batches, nov30); d.addBatch(DOLO, e1, 10);
  assertThatThrownBy(() -> bills.finalizeBill(d)).hasMessage("Batch E1 expired (Exp 11/26)");
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='DraftBookTest,BillServiceTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.**
  - **`BillDraft` reservations:** every stock check counts `reservations.heldByOthers(id)` on top of this bill's own lines. That covers the picker's `reserved` map, `addBatch` and `setUnits`. A shortfall says "Only N units in stock", or "Out of stock" when N is 0. When other open bills hold units of the product (for `addProduct`) or of the batch (for `addBatch`/`setUnits`), the message gets ` (M on other open bills)`.
  - **`DraftBook` loading:** on construction it reads `drafts` (oldest first) and rebuilds each bill's lines as `BillLine.of(product, batch, units).withDiscount(discount)`, with no stock checks.
  - **`DraftBook` saving changes:** every bill it creates or loads gets `setOnChange(() -> persist(draft))`. `persist` replaces the `drafts` row and its `draft_lines` in one transaction. An empty bill (no lines, blank phone and name) is deleted instead.
  - **`DraftBook.heldByOthers`:** sums the lines of the other bills in `open()` by batch.
  - **Idle time:** every change sets `updatedAt` to `LocalDateTime.now(clock)` (truncated to seconds) before `onChange` runs, and `persist` stores it in `drafts.updated_at`. Loading restores it. `removeIdle` closes each open bill whose `updatedAt + maxIdle` is not after now, in `open()` order.
  - **`BillService.finalizeBill`:** before saving, refuse any line whose expiry is before the clock's month ("Batch <no> expired (Exp MM/YY)"). Inside the save transaction, delete the `drafts` row with the bill's id; its lines go with it via `ON DELETE CASCADE`.

- [ ] **Step 4: Run** `mvn -q -pl core test` (all core tests, since `BillDraft` changed). Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Keep several open bills that share stock and survive restarts"
```

---

### Task 12: Schedule H1/X register

**Files:**
- Create: `core/src/main/java/com/medbilling/core/register/{RegisterEntry,ScheduleRegister}.java`
- Test: `core/src/test/java/com/medbilling/core/register/ScheduleRegisterTest.java`

**Interfaces:**
- Consumes: `Database` (Task 1); `Schedule` (Task 3); `Quantity` (Task 2); bills written by `BillService` (Task 10)
- Produces:
  - `record RegisterEntry(LocalDate date, String billNo, String productName, String batchNo, String quantity, Schedule schedule, String patientName, String patientAddress, String doctorName, String doctorAddress)`
  - `ScheduleRegister(Database)`: `List<RegisterEntry> entries(LocalDate from, LocalDate to)` (inclusive, H1 and X lines only, cancelled bills left out, by bill number then line); `static void writeCsv(List<RegisterEntry>, Writer)`

- [ ] **Step 1: Write the failing test.** Seed DOLO, CEFIX, METHYLPHEN with batches DL1, CF1, MP1. Bill 1: DOLO 10 + CEFIX 10, prescription ("Ravi Kumar", "", "Dr. Rao", "MG Road, Hyderabad"). Bill 2: METHYLPHEN 10, prescription ("Sita Devi", "Ameerpet", "Dr. Iyer", "Banjara Hills"). Bill 3: CEFIX 10 with any prescription, then cancelled.

```java
var entries = register.entries(TODAY, TODAY);
assertThat(entries).extracting(RegisterEntry::billNo, RegisterEntry::productName, RegisterEntry::quantity, RegisterEntry::schedule)
    .containsExactly(tuple("26-27/000001", "CEFIX 200 TAB", "1x10", Schedule.H1),
                     tuple("26-27/000002", "METHYLPHEN 10 TAB", "1x10", Schedule.X));
var out = new StringWriter();
ScheduleRegister.writeCsv(entries, out);
assertThat(out.toString().split("\r\n")).containsExactly(
    "Date,Bill No,Drug,Batch,Quantity,Schedule,Patient,Patient Address,Doctor,Doctor Address",
    "17-12-2026,26-27/000001,CEFIX 200 TAB,CF1,1x10,H1,Ravi Kumar,,Dr. Rao,\"MG Road, Hyderabad\"",
    "17-12-2026,26-27/000002,METHYLPHEN 10 TAB,MP1,1x10,X,Sita Devi,Ameerpet,Dr. Iyer,Banjara Hills");
assertThat(register.entries(TODAY.plusDays(1), TODAY.plusDays(2))).isEmpty();
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest=ScheduleRegisterTest`. Expected: compilation failure.

- [ ] **Step 3: Implement** with one query joining `bill_lines` to `bills`. Write the CSV with `CSVFormat.DEFAULT`, dates as `dd-MM-yyyy`.

- [ ] **Step 4: Run** the same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add Schedule H1/X register query and CSV export"
```

---

### Task 13: Shop settings and backups

**Files:**
- Create: `core/src/main/java/com/medbilling/core/settings/{ShopProfile,SettingsRepository}.java`, `core/src/main/java/com/medbilling/core/db/Backups.java`
- Test: `core/src/test/java/com/medbilling/core/settings/SettingsRepositoryTest.java`, `core/src/test/java/com/medbilling/core/db/BackupsTest.java`

**Interfaces:**
- Consumes: `Database` (Task 1)
- Produces:
  - `record ShopProfile(String name, String addressLine, String phone, String gstin, String drugLicence, String receiptPrinter, int receiptWidth, String labelPrinter)`; `static ShopProfile defaults()` = ("My Medical Store", "", "", "", "", "", 48, "")
  - `SettingsRepository(Database, Clock)`: `ShopProfile load()`, `void save(ShopProfile)`, `int draftExpiryMinutes()` (default 60), `void setDraftExpiryMinutes(int minutes)` (0–1440; 0 = keep open bills until saved or discarded), `boolean largeText()` (default false), `void setLargeText(boolean)`
  - `final class Backups`: `static Path backupNow(Database db, Path dir, LocalDate day)` → `dir/medbilling-YYYY-MM-DD.db` (replaced if it exists); `static void prune(Path dir, int keep)` (keeps the newest `keep` files named `medbilling-*.db`)

- [ ] **Step 1: Write the failing tests**

```java
// SettingsRepositoryTest
assertThat(settings.load()).isEqualTo(ShopProfile.defaults());
var shop = new ShopProfile("SAI MEDICALS", "12 MG Road, Hyderabad", "9800000000", "36ABCDE1234F1Z5",
    "20B/123 21B/124", "TVS RP3160", 32, "TSC TE244");
settings.save(shop);
assertThat(settings.load()).isEqualTo(shop);
assertThat(settings.draftExpiryMinutes()).isEqualTo(60);
settings.setDraftExpiryMinutes(15);
assertThat(settings.draftExpiryMinutes()).isEqualTo(15);
settings.setDraftExpiryMinutes(0);
assertThat(settings.draftExpiryMinutes()).isZero();
assertThatThrownBy(() -> settings.setDraftExpiryMinutes(1441))
    .hasMessage("Enter minutes from 0 to 1440 (0 keeps open bills until saved)");
assertThat(settings.largeText()).isFalse();
settings.setLargeText(true);
assertThat(settings.largeText()).isTrue();
// BackupsTest (@TempDir dir; db = in-memory with DOLO saved)
Path file = Backups.backupNow(db, dir, TODAY);
assertThat(file.getFileName().toString()).isEqualTo("medbilling-2026-12-17.db");
try (Database copy = Database.open(file)) {
  assertThat(new ProductRepository(copy, CLOCK).findAll()).containsExactly(DOLO);
}
Backups.backupNow(db, dir, TODAY);   // same day: replaced, no error
for (int i = 0; i < 35; i++)         // 2026-10-01 … 2026-11-04
  Files.createFile(dir.resolve("medbilling-" + LocalDate.of(2026, 10, 1).plusDays(i) + ".db"));
Backups.prune(dir, 30);
try (var files = Files.list(dir)) {
  assertThat(files.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".db")).sorted().toList())
      .hasSize(30).doesNotContain("medbilling-2026-10-01.db").contains("medbilling-2026-12-17.db");
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='SettingsRepositoryTest,BackupsTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** Settings are key/value rows (`shop.name`, `shop.address`, `shop.phone`, `shop.gstin`, `shop.dl`, `printer.receipt`, `printer.receipt.width`, `printer.label`, `drafts.expiry.minutes`, `ui.large_text`); missing keys take the default. `backupNow` creates the folder, deletes a same-day file, then runs SQLite's `backup to '<path>'` on the database connection. `prune` sorts matching names descending and deletes past `keep`.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add shop settings and daily database backups"
```

---

### Task 14: Receipts

**Files:**
- Create: `core/src/main/java/com/medbilling/core/print/{ReceiptFormatter,EscPos,PrinterOutput,PrintFailedException}.java`
- Test: `core/src/test/java/com/medbilling/core/print/{ReceiptFormatterTest,EscPosTest,PrinterOutputTest}.java`

**Interfaces:**
- Consumes: `Bill` (Task 10), `BillLine`, `BillCalculator` (Task 9), `ShopProfile` (Task 13), `Quantity`, `Expiry`, `Percent`, `Money` (Task 2)
- Produces:
  - `final class ReceiptFormatter`: `static List<String> format(Bill bill, ShopProfile shop)`
  - `final class EscPos`: `static byte[] encode(List<String> lines)`
  - `class PrintFailedException extends RuntimeException` (`PrintFailedException(String message)`, `PrintFailedException(String message, Throwable cause)`)
  - `final class PrinterOutput`: `static void sendRaw(String printerName, byte[] data)`, `static List<String> printerNames()`

- [ ] **Step 1: Write the failing tests.** Width W = `shop.receiptWidth()`. `center(s)` = left-padded by `(W − len) / 2`, no trailing spaces. `lr(left, right)` = left + spaces + right filling W (at least one space; left cut to fit). Layout, in order: centred shop name; centred address, `Ph: <phone>`, `GSTIN: <gstin>`, `DL: <dl>` (each skipped when blank); centred `** CANCELLED **` when cancelled; dashes; `Bill: <no>`; `Date: dd-MM-yyyy HH:mm`; `Customer: <name> <phone>` (trimmed; skipped when both blank); `Patient: <name>` and `Dr: <name>` when a prescription is set; dashes; per line: the product name (cut to W), then `lr("  " + batchNo + " " + MM/YY + " " + quantity, net)`; dashes; `lr("Gross", gross)`; `lr("Discount", "-" + discount)` when discount > 0; `lr("Round off", roundOff)` when non-zero; `lr("TOTAL Rs.", payable)`; dashes; per GST slab `GST <rate>% Tx <taxable> C <cgst> S <sgst>`; centred `Thank you. Get well soon!`. Amounts use `toPlainString()`.

```java
// ReceiptFormatterTest — bill built from BillCalculator over DOLO (20 units of DL1, 08/27, 10% off)
// and COFREX (1 unit of SY1, 01/27, 10% off); no. 26-27/000001 at 2026-12-17 14:00; shop from Task 13 test (width 32)
List<String> out = ReceiptFormatter.format(bill, shop);
assertThat(out).startsWith("          SAI MEDICALS");
assertThat(out).contains("-".repeat(32), "Bill: 26-27/000001", "Date: 17-12-2026 14:00",
    "DOLO 650 TAB", "  DL1 08/27 2x10" + " ".repeat(11) + "54.36",
    "COFREX SYRUP 100ML", "  SY1 01/27 1 PCS" + " ".repeat(9) + "103.50",
    "Gross" + " ".repeat(21) + "175.40", "Discount" + " ".repeat(18) + "-17.54",
    "Round off" + " ".repeat(19) + "0.14", "TOTAL Rs." + " ".repeat(17) + "158.00",
    "GST 5% Tx 51.77 C 1.29 S 1.30", "GST 18% Tx 87.71 C 7.89 S 7.90");
assertThat(out.get(out.size() - 1)).isEqualTo("   Thank you. Get well soon!");
assertThat(out).allMatch(l -> l.length() <= 32);
assertThat(ReceiptFormatter.format(cancelledCopyOf(bill), shop)).contains("        ** CANCELLED **");
// EscPosTest
assertThat(EscPos.encode(List.of("AB", "₹"))).containsExactly(
    0x1B, 0x40, 'A', 'B', 0x0A, '?', 0x0A, 0x0A, 0x0A, 0x0A, 0x0A, 0x1D, 0x56, 0x42, 0x00);
// PrinterOutputTest
assertThatThrownBy(() -> PrinterOutput.sendRaw("No Such Printer", new byte[] {1}))
    .isInstanceOf(PrintFailedException.class).hasMessage("Printer 'No Such Printer' not found");
```

(`containsExactly` on a `byte[]` takes `int` varargs via AssertJ's `containsExactly(int...)`.)

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='ReceiptFormatterTest,EscPosTest,PrinterOutputTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** `EscPos.encode`: `ESC @`, each line as US-ASCII (anything else becomes `?`) + LF, four more LFs, then `GS V 66 0`. `PrinterOutput.sendRaw` finds the `PrintService` by exact name (else the not-found message) and prints a `DocFlavor.BYTE_ARRAY.AUTOSENSE` doc; any `PrintException` becomes `PrintFailedException(e.getMessage(), e)`.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Format bills as thermal-printer receipts"
```

---

### Task 15: Stickers and the print gateway

**Files:**
- Create: `core/src/main/java/com/medbilling/core/print/{StickerJob,StickerRenderer,StickerPrinter,PrintGateway,DevicePrintGateway}.java`
- Test: `core/src/test/java/com/medbilling/core/print/{StickerRendererTest,DevicePrintGatewayTest}.java`

**Interfaces:**
- Consumes: `Product` (Task 3), `Batch` (Task 4), `Bill` (Task 10), `ShopProfile` (Task 13), `ReceiptFormatter`, `EscPos`, `PrinterOutput`, `PrintFailedException` (Task 14)
- Produces:
  - `record StickerJob(Product product, Batch batch, int copies)`
  - `final class StickerRenderer`: `static final int WIDTH_PX = 400, HEIGHT_PX = 200` (50 × 25 mm at 203 dpi); `static BufferedImage render(Product, Batch)`
  - `final class StickerPrinter`: `static void print(String printerName, List<BufferedImage> labels)`
  - `interface PrintGateway { void printReceipt(Bill bill, ShopProfile shop); void printStickers(List<StickerJob> jobs, ShopProfile shop); }`
  - `final class DevicePrintGateway implements PrintGateway`

- [ ] **Step 1: Write the failing tests**

```java
// StickerRendererTest
Batch dl1 = new Batch(UUID.randomUUID(), "MB0000001", DOLO.id(), "DL1", YearMonth.of(2027, 8),
    Money.ofPaise(3020), Money.ZERO, 140);
BufferedImage img = StickerRenderer.render(DOLO, dl1);
assertThat(img.getWidth()).isEqualTo(400);
assertThat(img.getHeight()).isEqualTo(200);
var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(img)));
assertThat(new MultiFormatReader().decode(bitmap).getText()).isEqualTo("MB0000001");
// DevicePrintGatewayTest (anyBill: a Bill built as in ReceiptFormatterTest)
var gateway = new DevicePrintGateway();
assertThatThrownBy(() -> gateway.printReceipt(anyBill, ShopProfile.defaults()))
    .isInstanceOf(PrintFailedException.class).hasMessage("No receipt printer set. Choose one in Settings.");
assertThatThrownBy(() -> gateway.printStickers(List.of(new StickerJob(DOLO, dl1, 1)), ShopProfile.defaults()))
    .hasMessage("No label printer set. Choose one in Settings.");
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='StickerRendererTest,DevicePrintGatewayTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.** The sticker is white, with: the product name in bold at the top (cut to fit); a Code 128 barcode of the short code (ZXing `Code128Writer`, about 360 × 90 px, with quiet zones); then `MB0000001  B:DL1  EXP 08/27  MRP 30.20`. `StickerPrinter` uses `java.awt.print.PrinterJob` on the named service, one 50 × 25 mm page per image (not-found message as in `PrinterOutput`). `DevicePrintGateway.printReceipt` = format → encode → `sendRaw(shop.receiptPrinter())`. `printStickers` repeats each job's image `copies` times. A blank printer name gives the messages above.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Render barcode stickers and add the print gateway"
```

---

### Task 16: Desktop shell, look and navigation

**Files:**
- Create: `desktop/pom.xml`; `desktop/src/main/java/com/medbilling/desktop/{Main,MedBillingApp,AppPaths,Services,Theme,Icons,MainView,MoneyLabel}.java`
- Create: `desktop/src/main/resources/com/medbilling/desktop/app.css`; `desktop/src/main/resources/fonts/` (five `.ttf` files and two licences, Step 2)
- Create: `desktop/src/test/java/com/medbilling/desktop/{AppPathsTest,ThemeTest,MainViewTest}.java`
- Modify: `pom.xml` (add module `desktop`, ikonli versions)

**Interfaces:**
- Consumes: every core service above; `Money` (Task 2); `SettingsRepository.largeText()` (Task 13); `Backups` (Task 13); `DevicePrintGateway` (Task 15)
- Produces:
  - `record Services(Database db, Clock clock, ProductRepository products, BarcodeRepository barcodes, BatchRepository batches, CustomerRepository customers, ProductSearch search, ScanResolver scanner, StockInService stockIn, BillService bills, DraftBook drafts, ScheduleRegister register, SettingsRepository settings, PrintGateway printing, Executor background)` with `static Services create(Database db, Clock clock, PrintGateway printing, Executor background)`
  - `final class AppPaths`: `static Path dataDir()` (system property `medbilling.home`, else `%APPDATA%\MedBilling` on Windows, else `~/.medbilling`)
  - `final class Theme`: `static void loadFonts()` (loads the five fonts once; later calls do nothing), `static void apply(Scene scene, boolean largeText)` (adds `app.css` once; turns the root style class `large-text` on or off)
  - `final class Icons`: `static FontIcon of(Feather icon)` (style class `icon`), `static Node barcode()` (an `SVGPath` of six vertical bars, style class `icon`)
  - `MainView extends BorderPane`: `MainView()`, `void addScreen(String id, String label, Feather icon, KeyCode key, Node content)`, `void show(String id)`, `String currentScreen()`, `void setStatus(String text)`. Left: `VBox` id `rail` (style class `rail`): the logo, one `ToggleButton` per screen (id `<id>Nav`, style class `rail-button`, text = label, icon above it, and under it a `Label` with style class `key` showing the key name, e.g. `F5`), then at the bottom `statusLabel`. Centre: the current screen.
  - `final class MoneyLabel extends HBox` (style class `money`): `void setAmount(Money)`, `void setSigned(boolean)` (show `+` before positive amounts), `String getText()`. Holds three `Label`s: `sign` (empty, `−` or `+`), `rupee` (`₹`) and `digits` (`toIndianString()` of the absolute amount).
  - `MedBillingApp`: `static MainView buildMainView(Services services)` (later tasks add their screen here)

- [ ] **Step 1: Write the build files.** `desktop/pom.xml`: `core`, `core` test-jar (`<type>test-jar</type>`, test scope), javafx-controls, ikonli-javafx, ikonli-feather-pack, testfx-junit5, junit-jupiter, assertj-core. Surefire `argLine`: `-Dtestfx.robot=glass -Dprism.order=sw`. In the parent: add module `desktop` and ikonli 12.4.0 to the versions.

- [ ] **Step 2: Add the fonts.** Static TTFs come from Google Fonts' CSS API, one request per weight (a browser User-Agent makes it answer with `.ttf` links):

```bash
cd desktop/src/main/resources && mkdir -p fonts && cd fonts
get() { curl -s -A "Mozilla/5.0" "https://fonts.googleapis.com/css2?family=$1:wght@$2" | grep -o 'https://[^)]*\.ttf' | xargs curl -s -o "$3.ttf"; }
get Atkinson+Hyperlegible+Next 400 AtkinsonHyperlegibleNext-Regular
get Atkinson+Hyperlegible+Next 600 AtkinsonHyperlegibleNext-SemiBold
get Atkinson+Hyperlegible+Next 700 AtkinsonHyperlegibleNext-Bold
get Atkinson+Hyperlegible+Mono 400 AtkinsonHyperlegibleMono-Regular
get Atkinson+Hyperlegible+Mono 600 AtkinsonHyperlegibleMono-SemiBold
curl -s -o OFL-Next.txt https://raw.githubusercontent.com/google/fonts/main/ofl/atkinsonhyperlegiblenext/OFL.txt
curl -s -o OFL-Mono.txt https://raw.githubusercontent.com/google/fonts/main/ofl/atkinsonhyperlegiblemono/OFL.txt
ls -l
```

Expected: five `.ttf` files of 20–60 KB and two licence files. The SemiBold files name themselves as their own families, `Atkinson Hyperlegible Next SemiBold` and `Atkinson Hyperlegible Mono SemiBold`, so CSS asks for semibold text by those family names; Regular and Bold share `Atkinson Hyperlegible Next`.

- [ ] **Step 3: Write the failing tests.**

```java
// ThemeTest extends ApplicationTest; start(Stage): Theme.loadFonts(); a VBox `root` holding Label "DOLO" (id dolo)
// and a MoneyLabel (id amount), in a 400 × 200 scene with Theme.apply(scene, false)
@Test void bundledFontsAreLoaded() {
  assertThat(Font.getFamilies()).contains("Atkinson Hyperlegible Next", "Atkinson Hyperlegible Next SemiBold",
      "Atkinson Hyperlegible Mono", "Atkinson Hyperlegible Mono SemiBold");
  assertThat(Font.font("Atkinson Hyperlegible Next", FontWeight.BOLD, 16).getName())
      .isEqualTo("Atkinson Hyperlegible Next Bold");
}
@Test void largeTextScalesEverything() {
  assertThat(lookup("#dolo").queryLabeled().getFont().getSize()).isEqualTo(16.0);
  interact(() -> Theme.apply(scene, true));
  assertThat(scene.getRoot().getStyleClass()).contains("large-text");
  assertThat(lookup("#dolo").queryLabeled().getFont().getSize()).isEqualTo(20.0);
  interact(() -> Theme.apply(scene, false));
  assertThat(scene.getRoot().getStyleClass()).doesNotContain("large-text");
}
@Test void moneyLabelDrawsRupeeInNextAndDigitsInMono() {
  MoneyLabel m = lookup("#amount").query();
  interact(() -> m.setAmount(Money.ofPaise(27300)));
  assertThat(m.getText()).isEqualTo("₹273.00");
  assertThat(lookup("#amount .rupee").queryLabeled().getFont().getFamily()).isEqualTo("Atkinson Hyperlegible Next");
  assertThat(lookup("#amount .digits").queryLabeled().getFont().getFamily()).startsWith("Atkinson Hyperlegible Mono");
  interact(() -> m.setAmount(Money.ofPaise(-1179)));
  assertThat(m.getText()).isEqualTo("−₹11.79");
  interact(() -> { m.setSigned(true); m.setAmount(Money.ofPaise(39)); });
  assertThat(m.getText()).isEqualTo("+₹0.39");
  interact(() -> m.setAmount(Money.ZERO));
  assertThat(m.getText()).isEqualTo("₹0.00");
}
// MainViewTest extends ApplicationTest; start(Stage): Theme.loadFonts(); view = new MainView();
// view.addScreen("billing", "Billing", Feather.FILE_TEXT, KeyCode.F1, new Label("B"));
// view.addScreen("stockin", "Stock in", Feather.PACKAGE, KeyCode.F5, new Label("S")); 1000 × 700 scene, Theme.apply
@Test void railButtonsAndKeysSwitchScreens() {
  assertThat(view.currentScreen()).isEqualTo("billing");
  clickOn("#stockinNav");
  assertThat(view.currentScreen()).isEqualTo("stockin");
  assertThat(lookup("#stockinNav").queryAs(ToggleButton.class).isSelected()).isTrue();
  type(KeyCode.F1);
  assertThat(view.currentScreen()).isEqualTo("billing");
  assertThat(lookup("#billingNav").queryAs(ToggleButton.class).isSelected()).isTrue();
}
@Test void clickingTheCurrentScreenKeepsIt() {
  clickOn("#billingNav");
  assertThat(view.currentScreen()).isEqualTo("billing");
  assertThat(lookup("#billingNav").queryAs(ToggleButton.class).isSelected()).isTrue();
}
@Test void railButtonsShowTheirKeys() {
  assertThat(lookup("#stockinNav .key").queryLabeled().getText()).isEqualTo("F5");
}
```

`AppPathsTest` sets `medbilling.home` and expects that path back.

- [ ] **Step 4: Run** `xvfb-run -a mvn -q -pl desktop -am verify -Dtest='ThemeTest,MainViewTest,AppPathsTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compilation failure.

- [ ] **Step 5: Implement.**
  - `app.css` holds every colour, font and size; Java code only sets style classes. On `.root`: the looked-up colours `-mb-foil: #E8EDEB`, `-mb-sheet: #FFFFFF`, `-mb-ink: #1D2B27`, `-mb-muted: #56665F`, `-mb-line: #D2DBD7`, `-mb-green: #0B7A4B`, `-mb-green-dark: #08603A`, `-mb-green-tint: #E3F2EA`, `-mb-red: #B3261E`, `-mb-red-tint: #FBE9E7`, `-mb-amber: #8A5A00`, `-mb-amber-tint: #FFF3D6`; `-fx-font-family: "Atkinson Hyperlegible Next"`, `-fx-font-size: 16px`, background `-mb-foil`, text `-mb-ink`, `-fx-focus-color: -mb-green`. `.root.large-text` sets `-fx-font-size: 20px`. Every other size is in `em`: buttons and text fields at least `2.75em` tall, item names `1.0625em`, the amount to collect `2.5em`, keycaps `0.6875em`. Style classes the screens use: `rail`, `rail-button` (`:selected` → `-mb-green-tint` with `-mb-green-dark` text), `logo`, `key` (keycap: Mono SemiBold, `-mb-muted`, 1px border, white), `sheet` (white, `-mb-line` border, `0.875em` radius), `primary` (green, white bold text), `danger` (red text and border), `bill-chip`, `bill-chip-close`, `stepper`, `money`, `rupee` (Next), `digits` (`"Atkinson Hyperlegible Mono"`), `rx-tag` (red on `-mb-red-tint`), `expiry-soon` (amber on `-mb-amber-tint`), `message` with `ok` (green) and `error` (red), `missing` (2px `-mb-red` border), `hint` (dashed `-mb-line` border, muted text), `drag-over` (green dashed border), `receipt` (white, Mono), `icon` (`-fx-icon-color: -mb-muted; -fx-icon-size: 18`, 22 under `.large-text`). Semibold text uses `-fx-font-family: "Atkinson Hyperlegible Next SemiBold"`.
  - `Theme.loadFonts` calls `Font.loadFont(Theme.class.getResourceAsStream("/fonts/<file>.ttf"), 16)` for each file. `apply` adds the stylesheet URL if missing, then adds or removes `large-text` on the root.
  - `MainView`: a `ToggleGroup` holds the rail buttons; selecting one shows its screen, and clicking the current one keeps it selected. A `KEY_PRESSED` event filter on the view maps each screen's key to `show(id)` and consumes it. The logo is a `-mb-green` rounded square with a white cross (`SVGPath`). `statusLabel` (style class `muted`, wraps) sits at the bottom of the rail.
  - `MoneyLabel`: `sign` is hidden (and unmanaged) when empty; the minus is U+2212.
  - `Main.main` calls `Application.launch(MedBillingApp.class, args)` (needed to run from a plain jar). `MedBillingApp.start`: open `dataDir/medbilling.db`; `Backups.backupNow` into `dataDir/backups` and `prune(…, 30)`; build `Services` with the system clock, `DevicePrintGateway` and a single daemon-thread executor; `Theme.loadFonts()`; `buildMainView(services)`, `setStatus("Backed up today at " + h:mm a in lower case)`; a 1366 × 768 scene (minimum 1024 × 700) with `Theme.apply(scene, settings.largeText())`, titled `MedBilling — <shop name>`. `stop()`: back up again and close the database. `buildMainView` returns an empty `MainView` until Task 17 adds the first screen.

- [ ] **Step 6: Run** the same command. Expected: all PASS.

- [ ] **Step 7: Commit**

```bash
git add pom.xml desktop
git commit -m "Add desktop shell with bundled fonts, theme and navigation rail"
```

---

### Task 17: Billing screen

Mockup: https://claude.ai/artifact/BNT3QTFn7Y4Nje8dqAGZD5 (the "Billing" and "Typing a name" boards).

**Files:**
- Create: `desktop/src/main/java/com/medbilling/desktop/{BillingPane,BillLinesTable,DiscountPicker,PrescriptionPanel,LinkCodeDialog}.java`
- Create: `desktop/src/test/java/com/medbilling/desktop/{FakePrintGateway,BillingPaneTest}.java`
- Modify: `MedBillingApp.buildMainView` (add `billing`, "Billing", `Feather.FILE_TEXT`, F1), `core/src/test/java/com/medbilling/core/TestData.java` (add `seededDb()`)

**Interfaces:**
- Consumes: `Services`, `Theme`, `Icons`, `MoneyLabel`, `MainView` (Task 16); `BillDraft`, `BillLine`, `BillTotals`, `Prescription` (Task 9); `BillService` (Task 10); `DraftBook` (Task 11); `Quantity`, `Percent`, `Expiry` (Task 2)
- Produces:
  - `BillingPane extends BorderPane` (`BillingPane(Services)`, `void removeIdleBills()`), node ids: `openBills` (`HBox` of bill chips), `newBillButton`, `scanField`, `qtyMinus`, `qtyField`, `qtyPlus`, `addButton`, `suggestions` (`ListView<Product>`), `messageLabel`, `billTitle`, `discountAllButton`, `discardButton`, `lines`, `emptyHint`, `phoneField`, `nameField`, `returningLabel`, `prescriptionPanel`, `itemsTotal`, `discountTotal`, `gstTotal`, `roundOff`, `totalLabel` (the last five are `MoneyLabel`s), `saveButton`, `saveNoPrintButton`
  - `interface LineActions { void setUnits(int index, int units); void typeUnits(int index, String text); void editDiscount(int index, Node anchor); void remove(int index); }`
  - `BillLinesTable extends TableView<BillLine>` (`BillLinesTable(LineActions, Clock)`, `void focusQuantity(int index)`); per-row nodes with style classes `line-minus`, `line-qty`, `line-plus`, `line-discount`, `line-remove`, `rx-tag`, `expiry-soon`
  - `DiscountPicker`: `static void show(Node anchor, IntConsumer onPick)` (a `Popup`; ids `discount0`, `discount5`, `discount10`, `discount15`, `discount20`, `discountInput`, `discountOk`, `discountError`)
  - `PrescriptionPanel extends VBox` (id `prescriptionPanel`; fields `patientName`, `patientAddress`, `doctorName`, `doctorAddress`): `void showFor(BillDraft draft)`, `Prescription read()`, `void markMissing(List<String> fields)`
  - `LinkCodeDialog.show(Window owner, String code, ProductSearch search)` → `Optional<Product>` (ids `linkSearch`, `linkResults`, `linkOk`)
  - `FakePrintGateway implements PrintGateway`: `List<Bill> receipts`, `List<StickerJob> stickerJobs`, `void failWith(String message)` (next calls throw `PrintFailedException(message)`)
  - `TestData.seededDb()`: in-memory db with DOLO, CEFIX, COFREX, METHYLPHEN saved; batches DL1 (DOLO, 2027-08, 3020, 140 → `MB0000001`), CF1 (CEFIX, 2027-03, 10900, 50 → `MB0000002`), SY1 (COFREX, 2027-08, 11500, 5 → `MB0000003`), MP1 (METHYLPHEN, 2027-05, 5000, 30 → `MB0000004`); EAN `8901234567890` linked to DOLO

- [ ] **Step 1: Write the failing tests.** `BillingPaneTest extends ApplicationTest`; `start(Stage)` builds `clock = new MutableClock(TestData.CLOCK)` and `Services.create(TestData.seededDb(), clock, fake, Runnable::run)`, calls `Theme.loadFonts()`, and shows a `BillingPane` (kept in field `pane`) in a 1278 × 768 scene (the space beside the rail on a 1366 × 768 screen) with `Theme.apply(scene, false)`.

```java
@Test void knownPhoneFillsNameAndMovesToItems() {
  services.customers().remember("9848012345", "Ravi Kumar");
  clickOn("#phoneField").write("98480 12345").type(KeyCode.ENTER);
  assertThat(lookup("#nameField").queryTextInputControl().getText()).isEqualTo("Ravi Kumar");
  assertThat(lookup("#returningLabel").query().isVisible()).isTrue();
  assertThat(lookup("#scanField").query().isFocused()).isTrue();
}
@Test void newPhoneAsksForNameAndIsRememberedOnSave() {
  clickOn("#phoneField").write("9000000001").type(KeyCode.ENTER);
  assertThat(lookup("#nameField").query().isFocused()).isTrue();
  assertThat(lookup("#returningLabel").query().isVisible()).isFalse();
  write("Sita").type(KeyCode.ENTER);
  write("MB0000003").type(KeyCode.ENTER).type(KeyCode.F10);
  assertThat(services.customers().nameFor("9000000001")).contains("Sita");
}
@Test void typedNameJumpsToQuantityThenAddsWithDefaultDiscount() {
  clickOn("#phoneField").type(KeyCode.ENTER);
  write("dolo");
  assertThat(lookup("#suggestions").queryListView().getItems().get(0)).isEqualTo(DOLO);
  type(KeyCode.ENTER);
  assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("1");
  write("2").type(KeyCode.ENTER);
  assertThat(lines()).extracting(BillLine::batchNo, BillLine::units, BillLine::discountBasisPoints)
      .containsExactly(tuple("DL1", 20, 1000));
  assertThat(total()).isEqualTo("₹54.00");
  assertThat(lookup("#scanField").query().isFocused()).isTrue();
}
@Test void stickerScanAddsOnePackAndStaysInScanField() {
  clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);
  assertThat(lines()).extracting(BillLine::productName, BillLine::units).containsExactly(tuple("COFREX SYRUP 100ML", 1));
  assertThat(total()).isEqualTo("₹115.00");
  assertThat(lookup("#scanField").query().isFocused()).isTrue();
}
@Test void unknownCodeIsLinkedOnceThenRecognised() {
  clickOn("#scanField").write("8909999999999").type(KeyCode.ENTER);
  clickOn("#linkSearch").write("cofrex").type(KeyCode.ENTER);
  assertThat(services.barcodes().findProductId("8909999999999")).contains(COFREX.id());
  clickOn("#scanField").write("8909999999999").type(KeyCode.ENTER);
  assertThat(lines()).extracting(BillLine::units).containsExactly(2);
}
@Test void everythingButTypingANameWorksWithTheMouse() {
  clickOn("#scanField").write("dolo");
  clickOn(lookup("#suggestions .list-cell").nth(0).queryAs(Node.class));   // adds one pack
  assertThat(lines()).extracting(BillLine::units).containsExactly(10);
  clickOn(lookup(".line-plus").queryButton());
  assertThat(lines().get(0).units()).isEqualTo(20);
  clickOn(lookup(".line-discount").queryButton()).clickOn("#discount5");
  assertThat(lines().get(0).discountBasisPoints()).isEqualTo(500);
  clickOn(lookup(".line-minus").queryButton());
  assertThat(lines().get(0).units()).isEqualTo(10);
  clickOn("#saveNoPrintButton");
  assertThat(message()).isEqualTo("Saved bill 26-27/000001");
  assertThat(lookup("#messageLabel").query().getStyleClass()).contains("ok");
  assertThat(fake.receipts).isEmpty();
}
@Test void addButtonUsesTheStepperQuantity() {
  clickOn("#scanField").write("dolo");
  clickOn("#qtyPlus").clickOn("#qtyPlus");
  assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("3");
  clickOn("#addButton");
  assertThat(lines()).extracting(BillLine::units).containsExactly(30);
  assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("1");
  clickOn("#qtyMinus");
  assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("1");
}
@Test void lineMinusStopsAtOnePackAndBinRemovesTheLine() {
  clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
  assertThat(lookup(".line-minus").queryButton().isDisabled()).isTrue();
  clickOn(lookup(".line-remove").queryButton());
  assertThat(lines()).isEmpty();
  assertThat(lookup("#emptyHint").queryLabeled().getText()).isEqualTo("Scan a pack, or type a medicine name above");
}
@Test void quantityDiscountAndDeleteKeys() {
  clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
  type(KeyCode.F4); write("15t").type(KeyCode.ENTER);
  assertThat(lines().get(0).units()).isEqualTo(15);
  type(KeyCode.F8); write("5").type(KeyCode.ENTER);
  assertThat(lines().get(0).discountBasisPoints()).isEqualTo(500);
  type(KeyCode.DELETE);
  assertThat(lines()).isEmpty();
}
@Test void prescriptionPanelAppearsForH1AndSaveNamesWhatIsMissing() {
  assertThat(lookup("#prescriptionPanel").query().isVisible()).isFalse();
  services.customers().remember("9848012345", "Ravi Kumar");
  clickOn("#phoneField").write("9848012345").type(KeyCode.ENTER);
  write("MB0000002").type(KeyCode.ENTER);
  assertThat(lookup("#lines .rx-tag").queryLabeled().getText()).isEqualTo("Rx H1");
  assertThat(lookup(".expiry-soon").queryAll()).hasSize(1);                 // CF1 expires 03/27
  assertThat(lookup("#prescriptionPanel").query().isVisible()).isTrue();
  assertThat(lookup("#patientName").queryTextInputControl().getText()).isEqualTo("Ravi Kumar");
  assertThat(lookup("#patientAddress").query().isVisible()).isFalse();
  clickOn("#saveButton");
  assertThat(message()).isEqualTo("Missing: doctor name, doctor address");
  assertThat(lookup("#messageLabel").query().getStyleClass()).contains("error");
  assertThat(lookup("#doctorName").query().getStyleClass()).contains("missing");
  assertThat(lookup("#doctorName").query().isFocused()).isTrue();
  write("Dr. Rao");
  clickOn("#doctorAddress").write("MG Road");
  clickOn("#saveButton");
  assertThat(message()).isEqualTo("Saved bill 26-27/000001");
  assertThat(fake.receipts).extracting(Bill::billNo).containsExactly("26-27/000001");
  assertThat(lines()).isEmpty();
  assertThat(lookup("#phoneField").query().isFocused()).isTrue();
}
@Test void printingFailureStillSavesTheBill() {
  fake.failWith("Printer 'X' not found");
  clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER).type(KeyCode.F10);
  assertThat(message()).isEqualTo("Saved bill 26-27/000001. Printing failed: Printer 'X' not found");
  assertThat(services.bills().findByNumber("26-27/000001")).isPresent();
}
@Test void onlyExpiredStockIsExplained() {
  Product old = TestData.product("OLDMED 5 TAB", "Oldmedicine");
  services.products().save(old); services.search().upsert(old);
  TestData.batch(services.batches(), old, "O1", "2026-11", 1000, 10);
  clickOn("#scanField").write("oldmed").type(KeyCode.ENTER).type(KeyCode.ENTER);
  assertThat(message()).isEqualTo("Only expired stock (Exp 11/26)");
}
@Test void severalOpenBillsKeepTheirOwnItemsAndShareStock() {
  clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);   // COFREX SY1 has 5
  type(KeyCode.F4); write("5").type(KeyCode.ENTER);                // bill 1 holds all 5
  type(KeyCode.F2);
  assertThat(openBills()).containsExactly("1. Walk-in  ₹575.00", "2. Walk-in  ₹0.00");
  assertThat(lookup("#phoneField").query().isFocused()).isTrue();
  type(KeyCode.ENTER).write("MB0000003").type(KeyCode.ENTER);
  assertThat(message()).isEqualTo("Out of stock (5 on other open bills)");
  write("MB0000001").type(KeyCode.ENTER);                          // DOLO on bill 2
  clickOn(lookup(".bill-chip").nth(0).queryAs(Node.class));
  assertThat(lines()).extracting(BillLine::productName).containsExactly("COFREX SYRUP 100ML");
  type(KeyCode.F10);
  assertThat(message()).isEqualTo("Saved bill 26-27/000001");
  assertThat(openBills()).containsExactly("1. Walk-in  ₹27.00");
  assertThat(lines()).extracting(BillLine::productName).containsExactly("DOLO 650 TAB");
}
@Test void closingABillFromItsTab() {
  clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
  clickOn("#newBillButton");
  clickOn(lookup(".bill-chip-close").nth(1).queryButton());          // empty: closes without asking
  assertThat(openBills()).containsExactly("1. Walk-in  ₹27.00");
  clickOn(lookup(".bill-chip-close").nth(0).queryButton());
  clickOn("OK");                                                      // "Discard this bill?"
  assertThat(openBills()).containsExactly("1. Walk-in  ₹0.00");
}
@Test void openBillsUntouchedForAnHourAreRemoved() {
  clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
  type(KeyCode.F2).type(KeyCode.ENTER).write("MB0000003").type(KeyCode.ENTER);
  clock.advance(Duration.ofMinutes(61));
  interact(pane::removeIdleBills);
  assertThat(message()).isEqualTo("Removed 2 open bills untouched for 60 minutes");
  assertThat(openBills()).containsExactly("1. Walk-in  ₹0.00");
  assertThat(lines()).isEmpty();
}
@Test void sixLinesFitOnACounterScreenWithoutScrolling() {
  for (String name : List.of("EXTRA ONE TAB", "EXTRA TWO TAB")) {
    Product p = TestData.product(name, "Testine");
    services.products().save(p); services.search().upsert(p);
    TestData.batch(services.batches(), p, name.substring(6, 9), "2027-06", 1000, 50);
  }
  clickOn("#scanField");
  for (String code : List.of("MB0000001", "MB0000002", "MB0000003", "MB0000004"))   // MP1 is Schedule X
    write(code).type(KeyCode.ENTER);
  write("extra one").type(KeyCode.ENTER).type(KeyCode.ENTER);
  write("extra two").type(KeyCode.ENTER).type(KeyCode.ENTER);
  assertThat(lines()).hasSize(6);
  assertThat(lookup("#lines .scroll-bar:vertical").queryAll()).noneMatch(Node::isVisible);
  Node save = lookup("#saveButton").query();
  assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY()).isLessThanOrEqualTo(768);
}
// helpers: List<BillLine> lines() { return lookup("#lines").queryTableView().getItems(); }
//          String message() { return lookup("#messageLabel").queryLabeled().getText(); }
//          String total() { return lookup("#totalLabel").<MoneyLabel>query().getText(); }
//          List<String> openBills() { accessible texts of the ToggleButtons in #openBills, in order }
```

- [ ] **Step 2: Run** `xvfb-run -a mvn -q -pl desktop -am verify -Dtest=BillingPaneTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compilation failure.

- [ ] **Step 3: Implement.** Lay the screen out as the mockup; every key below is a shortcut for a visible control, and that control shows the key in a `key` label.
  - **Layout:** top, `openBills`. Below it two columns. Left: the scan bar (`scanField` with `Icons.barcode()` and prompt `Scan a pack or type a medicine name`, then `qtyMinus`, `qtyField`, `qtyPlus`, `addButton` "Add"), `messageLabel`, then a `sheet`: header (`billTitle`, a line `<n> items. Started <h:mm am>.`, `discountAllButton` "Discount on all" with key `Ctrl F8`, `discardButton` "Discard bill" in `danger`), `lines`, `emptyHint` (style `hint`; `Scan a pack, or type a medicine name above` when the bill is empty, else `Scan the next pack, or type its name above`), and at the bottom a muted strip `Keys for the selected line:` F4 quantity, F8 discount, Del remove, Esc clear search. Right, a `sheet` 22em wide: `phoneField` and `nameField` side by side, `returningLabel` "Returning customer" (shown for a known phone), `prescriptionPanel`, the totals ("Items at MRP" `itemsTotal` = gross, "Discount" `discountTotal` = discount negated, "GST included" `gstTotal` = sum of the slabs' CGST + SGST, "Round off" `roundOff` signed, then "To collect" and `totalLabel` = payable at 2.5em), and at the bottom `saveButton` ("Save and print", printer icon, key `F10`, `primary`) and `saveNoPrintButton` ("Save without printing"). `billTitle` is `Bill for <customer name>`, else `Bill for <phone>`, else `Walk-in bill`.
  - **Open bills:** `BillingPane` edits one bill at a time from `drafts.open()`, starting with the first; if none are stored it calls `newDraft()`. Each open bill is an `HBox` with style class `bill-chip`: a `ToggleButton` (number badge, label, amount as a `MoneyLabel`; accessible text `<n>. <label>  ₹<payable>`, plus ` (dd MMM)` when started before today) followed by a `bill-chip-close` button (× icon, tooltip "Discard bill"). Chips refresh after every change. `newBillButton` ("New bill", key `F2`) or F2 starts a new bill, switches to it and focuses `phoneField`. Clicking a chip, Ctrl+1…9 or Ctrl+Tab switches bills. Switching reloads the customer fields, prescription panel and `lines` from that bill and focuses `scanField`, or `phoneField` if the bill is empty.
  - **Discarding:** `discardButton`, a chip's close button, or Esc on an empty `scanField` discard a bill. An empty bill closes without asking; otherwise an `Alert` asks "Discard this bill?" and OK calls `drafts.close`. Then the next open bill shows, or a new empty one.
  - **Idle bills:** `removeIdleBills()` runs once when the pane is built and then every 60 seconds (a `Timeline`). It calls `drafts.removeIdle(Duration.ofMinutes(settings.draftExpiryMinutes()))`, reading the setting each time so a change applies without a restart. If any were removed, it shows `Removed 1 open bill untouched for <m> minutes` (or `Removed <n> open bills …`) and refreshes the chips. If the bill on screen was among them, it shows the next open bill, or a new empty one when none are left.
  - **Customer:** focus starts on `phoneField`. Enter there: blank goes to `scanField`. Otherwise normalize it (an error goes to `messageLabel` and focus stays) and call `draft.setCustomer`. A known number fills `nameField`, shows `returningLabel` and goes to `scanField`; an unknown one clears `nameField` and focuses it. Enter on `nameField` calls `draft.setCustomer` and goes to `scanField`.
  - **Typing and scanning:** typing in `scanField` refreshes `suggestions` (`search(text, 20)`), shown in a popup under `scanField`, as wide as it, while it has items. Each cell shows the name (bold), `<generic>, pack of <n>` (just the generic when pack size is 1), the MRP of the earliest-expiring sellable batch, and the stock: `<n> packs in stock` when `sellableUnits` divides by the pack size, else `<n> <UNIT> in stock`, or an `Out of stock` tag. Under the list a muted line reads `Click a medicine to add it, or use ↑ ↓ and Enter. Typos still match.` Up/Down move the selection. Enter: `scanner.resolve(text)`. A batch or product hit adds one pack (`packSize` units) and keeps focus. An unknown code-like text opens `LinkCodeDialog`, links the code and adds one pack. Other text picks the selected (or first) suggestion, puts `1` (selected) in `qtyField` and focuses it; with no suggestion it shows `Nothing found for '<text>'`. Enter on `qtyField` adds `Quantity.parseUnits(text, packSize)` of that item and returns to a cleared `scanField`; Esc there cancels it.
  - **The same with the mouse:** clicking a suggestion adds `Quantity.parseUnits(qtyField text, packSize)` of it. `addButton` does what Enter does with the current text, except that a picked suggestion is added at once with the `qtyField` quantity instead of moving to `qtyField`. `qtyPlus` and `qtyMinus` add or take one from the whole number in `qtyField` (not below 1; anything that isn't a whole number becomes 1). After any add, `qtyField` goes back to `1`, `scanField` is cleared and focused.
  - `scanField` is cleared after every Enter, whether or not the item was added, so the next scan starts clean. Every core exception's message goes to `messageLabel`.
  - **Lines (`BillLinesTable`):** columns Item (name in bold, plus an `rx-tag` "Rx H", "Rx H1" or "Rx X"; second line the generic and pack as in suggestions), Batch (batch number in Mono; under it `Exp MM/YY`, with style `expiry-soon` when the expiry month is no more than 3 months after today's), Qty (a `stepper`: `line-minus`, `line-qty` text box, `line-plus`), MRP, Discount (`line-discount`, a rounded button reading `Percent.format(bp) + "%"`, tinted green when above 0), Amount (the line's net), and a `line-remove` bin button (tooltip "Remove"). Widths 31/15/19/10/9/10/6 %. Money columns are right-aligned Mono. The box shows `units ÷ packSize` when it divides evenly, else `<units>t`, with `Quantity.display` as its tooltip; Enter or leaving the box calls `typeUnits`. `line-plus` goes to the next whole pack above the current units and `line-minus` to the one below (one unit at a time when pack size is 1); `line-minus` is disabled when that would be 0. The selected line (clicked, else the last) has a green tint. `BillingPane` implements `LineActions` with `draft.setUnits`, `Quantity.parseUnits`, `DiscountPicker` and `draft.removeLine`, sending errors to `messageLabel`.
  - **Discounts:** `DiscountPicker.show` opens a small popup under its anchor with `0%`, `5%`, `10%`, `15%`, `20%` buttons and a `discountInput` box (focused) with `discountOk`. A button, Enter or OK passes basis points to `onPick` and closes; a bad typed value shows `Percent.parse`'s message in `discountError` and stays open; Esc or a click outside closes. A line's discount button calls `draft.setLineDiscount`; `discountAllButton` calls `draft.setAllDiscounts`.
  - **Keys:** an event filter on the pane. F4 calls `lines.focusQuantity(selected)` (focus and select its text). F8 opens `DiscountPicker` on the selected line's discount button, Ctrl+F8 on `discountAllButton`. Delete removes the selected line, but only when the focused text field is empty, so Delete still edits text. Esc clears the scan text, or discards as above when it is already empty. F10 fires `saveButton`.
  - **Prescription panel:** visible (and managed) only while `draft.needsRegisterDetails()`, under a heading "Prescription" with an `rx-tag` "Needed for <first Rx item's name>". Fields in two columns: patient name and doctor name, then patient address (only when a line's schedule needs it) and doctor or clinic address. When the panel appears with a blank patient name, it takes the customer name. Every edit calls `draft.setPrescription(panel.read())`, so the details stay with the bill. `markMissing` puts style class `missing` on the named fields (names as in `missingPrescriptionFields`), clears it from the rest and focuses the first.
  - **Saving:** `saveButton` (or F10) and `saveNoPrintButton` both call `draft.setCustomer(phone, name)` and `draft.setPrescription(panel.read())`. If `missingPrescriptionFields()` is not empty, show `Missing: ` + the names joined by `, ` and `markMissing` them, and stop. Otherwise `bills.finalizeBill`. `saveButton` then sends `printing.printReceipt` to `background`, posting the outcome with `Platform.runLater`: `Saved bill <no>` (style `ok`) or `Saved bill <no>. Printing failed: <message>` (style `error`); `saveNoPrintButton` shows `Saved bill <no>` without printing. Then call `drafts.close` on the saved bill and show the next open bill, focusing `scanField`. If no other bill is open, start a new empty one and focus `phoneField`. Any exception before saving goes to `messageLabel` (style `error`), and the bill stays open.
  - `messageLabel` uses style `ok` for saved bills without a print failure and removed idle bills, `error` for everything else, and keeps its text until the next message.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add desktop core/src/test
git commit -m "Add billing screen with mouse controls on every line"
```

---

### Task 18: Stock-in screen

**Files:**
- Create: `desktop/src/main/java/com/medbilling/desktop/StockInPane.java`
- Modify: `MedBillingApp.buildMainView` (add `stockin`, "Stock in", `Feather.PACKAGE`, F5)
- Test: `desktop/src/test/java/com/medbilling/desktop/StockInPaneTest.java`

**Interfaces:**
- Consumes: `Services`, `Theme`, `Icons` (Task 16); `FakePrintGateway`, `TestData.seededDb()` (Task 17); `InvoiceFiles`, `ParsedInvoice` (Task 7); `StockInService`, `StockInPreview`, `PreviewLine` (Task 8); `StickerJob`, `PrintGateway` (Task 15); `BarcodeRepository.hasCode` (Task 3)
- Produces: `StockInPane extends BorderPane` (`StockInPane(Services)`, `void loadFile(Path file)`, `boolean dropFiles(List<File> files)`), ids `distributorField`, `invoiceNoField`, `invoiceDatePicker`, `dropZone`, `chooseFileButton`, `previewTable` (`TableView<PreviewLine>`), `errorsList` (`ListView<String>`), `importButton`, `printStickersButton`, `stockInMessage`

- [ ] **Step 1: Write the failing tests** (`ApplicationTest`, seeded services, `@TempDir`):

```java
static final String CSV = """
    Item Name,Pack,Batch No,Exp,Qty,MRP,GST %
    DOLO 650 TAB,1x10,DL1,08/27,10+2,30.20,5
    NEWMOX 500 CAP,10'S,NX1,05/27,4,95.50,5
    """;
@Test void importAddsStockAndPrintsStickersOnlyForItemsWithoutBarcode() throws Exception {
  services.settings().save(new ShopProfile("SAI MEDICALS", "", "", "", "", "", 48, "TSC TE244"));
  clickOn("#distributorField").write("ABC Pharma");
  clickOn("#invoiceNoField").write("INV-1");
  Path file = Files.writeString(dir.resolve("inv.csv"), CSV);
  interact(() -> pane.loadFile(file));
  assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
  assertThat(lookup("#errorsList").queryListView().getItems()).isEmpty();
  clickOn("#importButton");
  assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-1");
  assertThat(services.batches().findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(260);
  assertThat(services.search().search("newmox", 5)).hasSize(1);
  clickOn("#printStickersButton");
  assertThat(fake.stickerJobs).extracting(j -> j.product().name(), StickerJob::copies)
      .containsExactly(tuple("NEWMOX 500 CAP", 4));
}
@Test void noStickerButtonWhenShopHasNoLabelPrinter() throws Exception {   // default settings: no label printer
  clickOn("#distributorField").write("ABC Pharma");
  clickOn("#invoiceNoField").write("INV-4");
  Path file = Files.writeString(dir.resolve("b.csv"), CSV);
  interact(() -> pane.loadFile(file));
  clickOn("#importButton");
  assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-4");
  assertThat(lookup("#printStickersButton").query().isVisible()).isFalse();
}
@Test void errorsBlockImport() throws Exception {
  clickOn("#distributorField").write("ABC Pharma");
  clickOn("#invoiceNoField").write("INV-2");
  Path file = Files.writeString(dir.resolve("bad.csv"), CSV.replace("08/27", "13/27"));
  interact(() -> pane.loadFile(file));
  assertThat(lookup("#errorsList").queryListView().getItems()).containsExactly("Row 2: expiry '13/27' not understood");
  assertThat(lookup("#importButton").queryButton().isDisabled()).isTrue();
}
@Test void excelInvoiceImportsLikeCsv() throws Exception {
  clickOn("#distributorField").write("ABC Pharma");
  clickOn("#invoiceNoField").write("INV-6");
  Workbook wb = new XSSFWorkbook();   // one sheet holding the CSV's three lines as cells
  Sheet sh = wb.createSheet("Invoice");
  List<String> lines = CSV.lines().toList();
  for (int i = 0; i < lines.size(); i++) {
    Row r = sh.createRow(i);
    String[] cells = lines.get(i).split(",");
    for (int c = 0; c < cells.length; c++) r.createCell(c).setCellValue(cells[c]);
  }
  Path file = dir.resolve("inv.xlsx");
  try (OutputStream out = Files.newOutputStream(file)) { wb.write(out); }
  interact(() -> pane.loadFile(file));
  assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
  clickOn("#importButton");
  assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-6");
}
@Test void droppingAnInvoiceFileLoadsItAndOtherFilesAreRefused() throws Exception {
  clickOn("#distributorField").write("ABC Pharma");
  clickOn("#invoiceNoField").write("INV-5");
  Path file = Files.writeString(dir.resolve("drop.csv"), CSV);
  assertThat(WaitForAsyncUtils.waitForAsyncFx(2000, () -> pane.dropFiles(List.of(file.toFile())))).isTrue();
  assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
  Path photo = Files.writeString(dir.resolve("photo.jpg"), "x");
  assertThat(WaitForAsyncUtils.waitForAsyncFx(2000, () -> pane.dropFiles(List.of(photo.toFile())))).isFalse();
  assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Drop a CSV or Excel file");
}
@Test void blankDistributorIsReported() throws Exception {
  clickOn("#invoiceNoField").write("INV-3");
  Path file = Files.writeString(dir.resolve("a.csv"), CSV);
  interact(() -> pane.loadFile(file));
  assertThat(lookup("#errorsList").queryListView().getItems()).contains("Enter the distributor name");
}
```

- [ ] **Step 2: Run** `xvfb-run -a mvn -q -pl desktop -am verify -Dtest=StockInPaneTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compilation failure.

- [ ] **Step 3: Implement.** `loadFile` calls `InvoiceFiles.read` on the FX thread (invoice files are small) and keeps the `ParsedInvoice`. The preview is rebuilt whenever the file, distributor, invoice number or date changes. The date defaults to today from the clock. `errorsList` shows `RowError.display()`, and `importButton` is enabled only when `canImport()`. Preview columns: Row, Item, New, Generic, Schedule, Disc %, Pack, Batch, Exp, Qty+Free, MRP, GST %. Generic (text) and Schedule (`ComboBoxTableCell`) are editable for new items; Disc % (`Percent.parse`) for every row. Edits go through `replaceProduct`, and an error message goes to `stockInMessage`. Import: `commit`, then `Imported <n lines> items from <invoice no>`. Keep sticker jobs for touched batches whose product has no linked code, with copies = packs + free summed per batch. Then clear the file, fields and table. `printStickersButton` is hidden by default. After an import it is shown only when `settings().load().labelPrinter()` is not blank and there are sticker jobs; the setting is read at import time, so a change in Settings applies without a restart. Nothing prints until the button is clicked. Printing runs on `background`: `Sent <n> stickers to the label printer` or `Printing failed: <message>`. Layout: the invoice fields in one row at the top; under them `dropZone`, a `hint` box with an upload icon, `Drop the distributor's invoice file (CSV or Excel) here` and `chooseFileButton` ("Choose file"); then `errorsList` (only while it has items, red text), `previewTable`, and a bottom row with `importButton` ("Import", `primary`), `printStickersButton` and `stockInMessage`. Once a file is loaded the drop zone shrinks to one line naming the file, still accepting a new drop. `dropZone` accepts a drag (`TransferMode.COPY`, style `drag-over` while it hovers) when it carries a file ending in `.csv`, `.xlsx` or `.xls` (any case), and on drop calls `dropFiles`, which loads the first such file and returns true, or shows `Drop a CSV or Excel file` and returns false. `chooseFileButton` opens a `FileChooser` with one filter, "Invoice files" (`*.csv`, `*.xlsx`, `*.xls`), and calls `loadFile`.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add desktop
git commit -m "Add stock-in screen with invoice preview and stickers"
```

---

### Task 19: Bills and settings screens

**Files:**
- Create: `desktop/src/main/java/com/medbilling/desktop/{BillsPane,SettingsPane}.java`
- Modify: `MedBillingApp.buildMainView` (add `bills`, "Bills", `Feather.ARCHIVE`, F6 and `settings`, "Settings", `Feather.SLIDERS`, F9)
- Test: `desktop/src/test/java/com/medbilling/desktop/{BillsPaneTest,SettingsPaneTest}.java`

**Interfaces:**
- Consumes: `Services`, `Theme`, `Icons` (Task 16); `FakePrintGateway`, `TestData.seededDb()` (Task 17); `BillService`, `Bill` (Task 10); `ScheduleRegister` (Task 12); `SettingsRepository`, `ShopProfile` (Task 13); `ReceiptFormatter`, `PrinterOutput.printerNames` (Task 14)
- Produces:
  - `BillsPane extends BorderPane` (`BillsPane(Services)`, `void refresh()`, `void exportRegister(Path file, LocalDate from, LocalDate to)`), ids `billsDate`, `billsTable` (`TableView<Bill>`), `billPreview`, `reprintButton`, `cancelBillButton`, `registerFrom`, `registerTo`, `exportRegisterButton`, `billsMessage`
  - `SettingsPane extends BorderPane` (`SettingsPane(Services)`), ids `shopName`, `shopAddress`, `shopPhone`, `shopGstin`, `shopDl`, `receiptPrinter`, `receiptWidth`, `labelPrinter`, `draftExpiryMinutes`, `largeText`, `saveSettingsButton`, `settingsMessage`

- [ ] **Step 1: Write the failing tests**

```java
// BillsPaneTest — one DOLO bill (10 units) saved through services.bills() before start
@Test void listsReprintsAndCancels() {
  TableView<Bill> table = lookup("#billsTable").queryTableView();
  assertThat(table.getItems()).extracting(Bill::billNo).containsExactly("26-27/000001");
  assertThat(lookup("#reprintButton").queryButton().isDisabled()).isTrue();
  clickOn(lookup("#billsTable .table-row-cell").nth(0).queryAs(Node.class));
  assertThat(lookup("#billPreview .label").queryAllAs(Label.class)).extracting(Label::getText)
      .anyMatch(t -> t.contains("26-27/000001"));
  clickOn("#reprintButton");
  assertThat(fake.receipts).hasSize(1);
  clickOn("#cancelBillButton"); clickOn("OK");
  assertThat(services.bills().findByNumber("26-27/000001").orElseThrow().cancelled()).isTrue();
  assertThat(services.batches().findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(140);
}
@Test void exportsRegister(@TempDir Path dir) throws Exception {
  Path out = dir.resolve("register.csv");
  interact(() -> pane.exportRegister(out, TODAY, TODAY));
  assertThat(Files.readString(out)).startsWith("Date,Bill No,Drug,Batch,Quantity,Schedule");
  assertThat(lookup("#billsMessage").queryLabeled().getText()).isEqualTo("Saved register to register.csv");
}
// SettingsPaneTest
@Test void savesShopProfile() {
  clickOn("#shopName").push(KeyCode.CONTROL, KeyCode.A).write("SAI MEDICALS");
  clickOn("#saveSettingsButton");
  assertThat(services.settings().load().name()).isEqualTo("SAI MEDICALS");
  assertThat(lookup("#settingsMessage").queryLabeled().getText()).isEqualTo("Settings saved");
}
@Test void savesOpenBillTimeLimit() {
  assertThat(lookup("#draftExpiryMinutes").queryTextInputControl().getText()).isEqualTo("60");
  clickOn("#draftExpiryMinutes").push(KeyCode.CONTROL, KeyCode.A).write("30");
  clickOn("#saveSettingsButton");
  assertThat(services.settings().draftExpiryMinutes()).isEqualTo(30);
}
@Test void largeTextAppliesAtOnce() {
  clickOn("#largeText");
  clickOn("#saveSettingsButton");
  assertThat(services.settings().largeText()).isTrue();
  assertThat(lookup("#largeText").query().getScene().getRoot().getStyleClass()).contains("large-text");
}
```

- [ ] **Step 2: Run** `xvfb-run -a mvn -q -pl desktop -am verify -Dtest='BillsPaneTest,SettingsPaneTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compilation failure.

- [ ] **Step 3: Implement.**
  - `BillsPane`: `billsDate` defaults to today; the table (left) shows Bill no, Time, Customer, Items, Total, Status (a red `Cancelled` tag, else blank) for `billsOn(date)`. With no bills it shows `No bills on <d MMM yyyy>`. On the right, `billPreview` (style `receipt`, 24em wide) shows the selected bill as the customer's receipt, one Mono `Label` per line of `ReceiptFormatter.format(bill, settings.load())`, with `reprintButton` ("Reprint", printer icon) and `cancelBillButton` ("Cancel bill", `danger`) under it; both are disabled until a bill is selected.
  - Reprint sends the selected bill to `printing` on `background`.
  - Cancel asks a confirmation `Alert` ("Cancel bill <no>? Stock will be returned.") and refreshes.
  - `exportRegisterButton` opens a save `FileChooser` and calls `exportRegister`. It writes `writeCsv(entries(from, to))` and sets `Saved register to <file name>`.
  - `SettingsPane` loads the profile into fields. Printers are editable `ComboBox`es filled from `printerNames()`, and width is a `ComboBox<Integer>` of 32 and 48. The label printer's prompt text reads `Leave empty if you don't print stickers`. `draftExpiryMinutes` is a text field labelled `Remove unsaved open bills after (minutes, 0 = never)`. `largeText` is a `CheckBox` "Large text (for a screen across the counter)". Save stores the profile, `setDraftExpiryMinutes` and `setLargeText`, calls `Theme.apply(getScene(), largeText)`, then shows `Settings saved`. The fields sit in labelled groups (Shop, Printers, Billing, Display) on one scrolling page. A value that isn't a whole number, or is out of range, shows the repository's message and saves nothing.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add desktop
git commit -m "Add bills, register export and settings screens"
```

---

### Task 20: Counter numbers and the change log

**Files:**
- Create: `core/src/main/java/com/medbilling/core/sync/{Json,Change,ChangeLog,PurchaseChange}.java`, `core/src/main/java/com/medbilling/core/settings/CounterRole.java`
- Modify: `core/pom.xml` (add gson); `ProductRepository`, `BarcodeRepository`, `CustomerRepository` (Task 3); `StockInService` (Task 8); `BillNumbers`, `BillService` (Task 10); `SettingsRepository` (Task 13)
- Test: `core/src/test/java/com/medbilling/core/sync/ChangeLogTest.java`; add tests to `BillNumbersTest` and `SettingsRepositoryTest`

**Interfaces:**
- Consumes: `Database` (Task 1); the repositories and services named above; `Bill` (Task 10); `InvoiceParser` (Task 7)
- Produces:
  - `record Change(long seq, UUID id, int counter, String kind, String entity, String body, LocalDateTime createdAt)`. `seq` is the change's position in this database's log; it means nothing on another counter.
  - `final class Json`: `static Gson gson()` (one shared instance; type adapters write `LocalDate`, `LocalDateTime` and `YearMonth` as ISO text)
  - `record PurchaseChange(UUID id, String distributor, String invoiceNo, LocalDate invoiceDate, LocalDateTime importedAt, List<BatchIn> batches, List<Line> lines)` with nested `record BatchIn(UUID id, String shortCode, UUID productId, String batchNo, YearMonth expiry, Money mrp, Money purchaseRate)` and `record Line(int rowNo, UUID batchId, int packs, int freePacks, Money rate, int units)` (`units` = units added to the batch by that row)
  - `final class ChangeLog`: `static void record(Connection c, LocalDateTime at, String kind, String entity, Object body)`; `ChangeLog(Database)`: `List<Change> after(long seq, int exceptCounter, int limit)` (seq above `seq`, made by any counter but `exceptCounter`; 0 excludes none), `List<Change> madeBy(int counter, long afterSeq, int limit)`, `long lastSeq()` (0 when empty); lists are in seq order
  - `enum CounterRole { STANDALONE, MAIN, JOINED }`
  - `SettingsRepository` gains `int counterNumber()` (default 1), `CounterRole counterRole()` (default `STANDALONE`), `void setCounter(int number, CounterRole role)`, `String get(String key, String fallback)`, `void put(String key, String value)`, `static boolean isShopWide(String key)` (`shop.*` and `drafts.*`)
  - `BillNumbers` gains `static String format(String fy, int counter, long sequence)` (counter 1 → `26-27/000001`, counter n → `26-27/Cn-000001`) and `static int counterOf(String billNo)`

- [ ] **Step 1: Write the failing tests**

```java
// ChangeLogTest — in-memory db with the core repositories and services over it
@Test void everySharedWriteIsLogged() {
  products.save(DOLO);
  barcodes.link("8901234567890", DOLO.id());
  customers.remember("9848012345", "Ravi Kumar");
  settings.save(new ShopProfile("SAI MEDICALS", "", "", "", "", "TVS RP3160", 32, ""));
  stockIn.commit(stockIn.preview("ABC Pharma", "INV-1", TODAY,
      InvoiceParser.parseCsv(new StringReader(InvoiceParserTest.MESSY_CSV))));
  BillDraft d = new BillDraft(batches, CLOCK); d.addProduct(DOLO, 10);
  Bill bill = bills.finalizeBill(d);
  bills.cancel(bill.billNo());
  List<Change> all = log.after(0, 0, 100);
  assertThat(all).extracting(Change::kind).containsExactly(
      "product", "barcode", "customer", "setting", "product", "product", "purchase", "bill", "cancel");
  assertThat(all).extracting(Change::counter).containsOnly(1);
  assertThat(all.get(1).entity()).isEqualTo("8901234567890");
  assertThat(all.get(3).entity()).isEqualTo("shop.name");        // printer and width stay on this counter
  assertThat(Json.gson().fromJson(all.get(6).body(), PurchaseChange.class).lines()).hasSize(3);
  assertThat(Json.gson().fromJson(all.get(7).body(), Bill.class)).isEqualTo(bill);
  assertThat(all.get(8).entity()).isEqualTo(bill.id().toString());
}
@Test void failedSaveLogsNothing() {
  products.save(DOLO); Batch b1 = batch(batches, DOLO, "B1", "2027-08", 3020, 20);
  BillDraft d = new BillDraft(batches, CLOCK); d.addProduct(DOLO, 20);
  batches.removeUnits(b1.id(), 15);
  long before = log.lastSeq();
  assertThatThrownBy(() -> bills.finalizeBill(d)).isInstanceOf(StockException.class);
  assertThat(log.lastSeq()).isEqualTo(before);
}
@Test void readingTheLogByCounter() {
  products.save(DOLO);
  customers.remember("9848012345", "Ravi");
  settings.setCounter(2, CounterRole.JOINED);                     // not shared: logs nothing
  customers.remember("9848011111", "Sita");
  assertThat(log.lastSeq()).isEqualTo(3);
  assertThat(log.after(0, 2, 100)).extracting(Change::entity).containsExactly(DOLO.id().toString(), "9848012345");
  assertThat(log.after(1, 0, 1)).extracting(Change::entity).containsExactly("9848012345");
  assertThat(log.madeBy(2, 0, 100)).extracting(Change::entity).containsExactly("9848011111");
}
@Test void secondCounterNumbersItsOwnBills() {
  products.save(DOLO); batch(batches, DOLO, "B1", "2027-08", 3020, 30);
  settings.setCounter(2, CounterRole.JOINED);
  BillDraft d = new BillDraft(batches, CLOCK); d.addProduct(DOLO, 10);
  assertThat(bills.finalizeBill(d).billNo()).isEqualTo("26-27/C2-000001");
}
// BillNumbersTest
assertThat(BillNumbers.format("26-27", 1, 7)).isEqualTo("26-27/000007");
assertThat(BillNumbers.format("26-27", 2, 1)).isEqualTo("26-27/C2-000001");
assertThat(BillNumbers.counterOf("26-27/C2-000001")).isEqualTo(2);
assertThat(BillNumbers.counterOf("26-27/000001")).isEqualTo(1);
// SettingsRepositoryTest (fresh in-memory db)
@Test void onlyShopWideSettingsAreShared() {
assertThat(settings.counterNumber()).isEqualTo(1);
assertThat(settings.counterRole()).isEqualTo(CounterRole.STANDALONE);
assertThat(SettingsRepository.isShopWide("shop.name")).isTrue();
assertThat(SettingsRepository.isShopWide("drafts.expiry.minutes")).isTrue();
assertThat(SettingsRepository.isShopWide("printer.receipt")).isFalse();
assertThat(SettingsRepository.isShopWide("ui.large_text")).isFalse();
assertThat(SettingsRepository.isShopWide("counter.number")).isFalse();
var shop = new ShopProfile("SAI MEDICALS", "", "", "", "", "", 48, "");
settings.save(shop); settings.save(shop);                         // unchanged values log nothing
settings.setDraftExpiryMinutes(30);
assertThat(new ChangeLog(db).after(0, 0, 100)).extracting(Change::entity)
    .containsExactly("shop.name", "drafts.expiry.minutes");
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='ChangeLogTest,BillNumbersTest,SettingsRepositoryTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.**
  - `core/pom.xml`: add `com.google.code.gson:gson:2.15.0`.
  - `ChangeLog.record` inserts a row with a random id, the counter from the `counter.number` setting read on `c` (1 if missing), `at` truncated to seconds, and `Json.gson().toJson(body)`. It runs inside the caller's transaction, so a write that rolls back leaves no change.
  - What each write records, in the same transaction as the write:

    | Where | kind | entity | body |
    |---|---|---|---|
    | `ProductRepository.save` | `product` | product id | the `Product` |
    | `BarcodeRepository.link` | `barcode` | code | `{"code", "productId"}` |
    | `CustomerRepository.remember` | `customer` | phone | `{"phone", "name"}` |
    | `SettingsRepository.put` (shop-wide key whose value changed) | `setting` | key | `{"key", "value"}` |
    | `StockInService.commit`, after its rows | `purchase` | purchase id | `PurchaseChange` (batches = those the invoice touched, as they were inserted or found) |
    | `BillService.finalizeBill`, after the bill rows | `bill` | bill id | the saved `Bill` |
    | `BillService.cancel` | `cancel` | bill id | `{"billId", "cancelledAt"}` |

    `commit` saves only new and edited products (as Task 8 says), so an unchanged item logs nothing. A product saved inside `commit` is logged before the purchase, so another counter learns the item before its stock.
  - `SettingsRepository`: `save`, `setDraftExpiryMinutes`, `setLargeText` and `setCounter` all write through `put`. A missing key counts as its default when deciding whether a value changed. `setCounter` writes `counter.number` and `counter.role`.
  - `BillService.finalizeBill` takes the sequence `"bill:" + fy` on counter 1 and `"bill:" + fy + ":C" + n` on counter n, and formats with the three-argument `format`.

- [ ] **Step 4: Run** the same command, then `mvn -q -pl core test`. Expected: all PASS (earlier tests are untouched).

- [ ] **Step 5: Commit**

```bash
git add core/pom.xml core/src
git commit -m "Log every shared write as a change and number bills per counter"
```

---

### Task 21: Applying another counter's changes

**Files:**
- Create: `core/src/main/java/com/medbilling/core/sync/ChangeApplier.java`
- Create: `core/src/test/java/com/medbilling/core/sync/{TestShop,ChangeApplierTest}.java`

**Interfaces:**
- Consumes: `Database` (Task 1); `Product` (Task 3); `ProductSearch` (Task 5); `Bill`, `BillService` (Task 10); `SettingsRepository`, `CounterRole` (Tasks 13, 20); `Change`, `ChangeLog`, `Json`, `PurchaseChange` (Task 20)
- Produces:
  - `ChangeApplier(Database, ProductSearch)`: `boolean apply(Change change)` (false, and nothing changes, when the change id is already in the log)
  - `public final class TestShop` (test code, reused by Tasks 22–23): `TestShop(int counter, Clock clock)` (in-memory db; counter 1 is `MAIN`, others `JOINED`), `TestShop(Database db, Clock clock)` (over an existing db, counter left as stored); public fields `db`, `products`, `barcodes`, `batches`, `customers`, `search`, `stockIn`, `bills`, `settings`, `log`, `applier`; `void importInvoice(String invoiceNo, String csv)` (distributor "ABC Pharma", dated `TODAY`); `Bill sell(Product p, int units)`; `Product dolo()` (the item named DOLO 650 TAB); `static void ship(TestShop from, TestShop to)` (applies every change in `from`'s log to `to`, in order); `static final String DOLO_CSV` = header `Item Name,Pack,Batch No,Exp,Qty,MRP,GST %` and row `DOLO 650 TAB,1x10,DL1,08/27,10+2,30.20,5`

- [ ] **Step 1: Write the failing tests** (`main = new TestShop(1, CLOCK)`, `c2 = new TestShop(2, CLOCK)`)

```java
@Test void stockInOnMainReachesTheCounter() {
  main.importInvoice("INV-1", DOLO_CSV);
  ship(main, c2);
  assertThat(c2.search.search("dolo", 5)).extracting(Product::name).containsExactly("DOLO 650 TAB");
  assertThat(c2.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(120);
}
@Test void billOnCounterTakesStockOnMain() {
  main.importInvoice("INV-1", DOLO_CSV); ship(main, c2);
  Bill bill = c2.sell(c2.dolo(), 20);
  assertThat(bill.billNo()).isEqualTo("26-27/C2-000001");
  ship(c2, main);
  assertThat(main.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(100);
  assertThat(main.bills.findByNumber("26-27/C2-000001")).contains(bill);
}
@Test void applyingTwiceChangesNothing() {
  main.importInvoice("INV-1", DOLO_CSV);
  ship(main, c2);
  Change purchase = main.log.after(0, 0, 100).stream().filter(c -> c.kind().equals("purchase")).findFirst().orElseThrow();
  assertThat(c2.applier.apply(purchase)).isFalse();
  ship(main, c2);
  assertThat(c2.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(120);
}
@Test void lastStripSoldOnTwoCountersKeepsBothBills() {   // Review Focus 2
  main.importInvoice("INV-1", "Item Name,Pack,Batch No,Exp,Qty,MRP,GST %\nDOLO 650 TAB,1x10,DL1,08/27,1,30.20,5\n");
  ship(main, c2);
  main.sell(main.dolo(), 10);                            // cut off from each other,
  c2.sell(c2.dolo(), 10);                                // both sell the one strip
  ship(main, c2); ship(c2, main);
  for (TestShop s : List.of(main, c2)) {
    assertThat(s.bills.billsOn(TODAY)).extracting(Bill::billNo).containsExactly("26-27/000001", "26-27/C2-000001");
    assertThat(s.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(-10);
    assertThat(s.batches.sellableUnits(s.dolo().id(), TODAY)).isZero();
  }
  assertThatThrownBy(() -> c2.sell(c2.dolo(), 10)).isInstanceOf(StockException.class);
}
@Test void cancellingOnTwoCountersRestoresStockOnce() {
  main.importInvoice("INV-1", DOLO_CSV);
  Bill bill = main.sell(main.dolo(), 20);
  ship(main, c2);
  main.bills.cancel(bill.billNo()); c2.bills.cancel(bill.billNo());
  ship(main, c2); ship(c2, main);
  for (TestShop s : List.of(main, c2)) {
    assertThat(s.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(120);
    assertThat(s.bills.findByNumber(bill.billNo()).orElseThrow().cancelled()).isTrue();
  }
}
@Test void laterChangeWinsOnBothCounters() {
  MutableClock clock = new MutableClock(CLOCK);
  TestShop a = new TestShop(1, clock), b = new TestShop(2, clock);
  a.customers.remember("9848012345", "Ravi");
  clock.advance(Duration.ofMinutes(1));
  b.customers.remember("9848012345", "Ravi Kumar");
  ship(b, a);                                            // the newer name reaches a first,
  ship(a, b);                                            // then a's older one reaches b
  assertThat(a.customers.nameFor("9848012345")).contains("Ravi Kumar");
  assertThat(b.customers.nameFor("9848012345")).contains("Ravi Kumar");
}
@Test void sharedSettingsArriveButPrintersStayLocal() {
  c2.settings.save(new ShopProfile("My Medical Store", "", "", "", "", "EPSON TM-T82", 48, ""));
  main.settings.save(new ShopProfile("SAI MEDICALS", "12 MG Road", "", "", "", "TVS RP3160", 32, "TSC TE244"));
  main.settings.setDraftExpiryMinutes(30);
  ship(main, c2);
  assertThat(c2.settings.load()).isEqualTo(
      new ShopProfile("SAI MEDICALS", "12 MG Road", "", "", "", "EPSON TM-T82", 48, ""));
  assertThat(c2.settings.draftExpiryMinutes()).isEqualTo(30);
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest=ChangeApplierTest`. Expected: compilation failure.

- [ ] **Step 3: Implement** `apply`, all in one transaction. Insert the change into `changes` with `INSERT OR IGNORE` (its own id, counter, kind, entity, body and time, and a new local seq); if no row went in, return false. Otherwise apply it with the applier's own SQL (the same columns the repositories write), so nothing it applies is logged a second time as a new change:
  - `product`, `barcode`, `customer`, `setting`: the later change wins. Compare this change with the newest other change already logged for the same kind and entity, ordered by (`createdAt`, `counter`, `id` as text). Apply only if this one is newer. Products and barcodes are upserts by id or code (`ON CONFLICT … DO UPDATE`, never `REPLACE`, which would break batches pointing at the product). Customers are upserts by phone. Settings apply only when `isShopWide(key)`. A product also goes into the search with `upsert`.
  - `purchase`: insert the purchase (`INSERT OR IGNORE`), insert each batch that isn't there yet with 0 units, add each line's `units` to its batch and insert the line.
  - `bill`: insert the bill and its lines as `BillService` does, then subtract each line's units from its batch. Stock may go below zero here and only here.
  - `cancel`: `UPDATE bills SET cancelled = 1, cancelled_at = ? WHERE id = ? AND cancelled = 0`. If a row changed, add each line's units back.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Apply other counters' changes once each, later change wins"
```

---

### Task 22: Counters talking over the shop network

**Files:**
- Create: `core/src/main/java/com/medbilling/core/sync/{ShopKey,Sealed,SyncException,WrongKeyException,SyncServer,SyncClient,SyncStatus,CounterInfo,CounterFinder,FoundMain}.java`
- Modify: `core/src/main/java/com/medbilling/core/db/Database.java` (add `restoreFrom`)
- Test: `core/src/test/java/com/medbilling/core/sync/{ShopKeyTest,SyncTest}.java`

**Interfaces:**
- Consumes: `Database`, `Backups` (Tasks 1, 13); `SettingsRepository`, `CounterRole` (Task 20); `ChangeLog`, `Change`, `Json` (Task 20); `ChangeApplier`, `TestShop` (Task 21)
- Produces:
  - `Database.restoreFrom(Path file)`: replaces this database's contents with the file's (SQLite `restore from`), `synchronized` like the other methods
  - `final class ShopKey`: `static String generate()`, `static String normalize(String typed)`, `static String display(String key)`, `static SecretKey derive(String key)`
  - `final class Sealed`: `static byte[] seal(SecretKey key, String purpose, byte[] plain)`, `static byte[] open(SecretKey key, String purpose, byte[] sealed)`
  - `class SyncException extends RuntimeException` (`SyncException(String message)`); `class WrongKeyException extends SyncException` (message `Wrong shop key`)
  - `SyncServer(Database, ChangeApplier, ChangeLog, SettingsRepository, Clock)`: `void start(int httpPort, int discoveryPort) throws IOException` (0 = any free port), `int port()`, `int discoveryPort()`, `void stop()`, `List<CounterInfo> counters()` (by number)
  - `record CounterInfo(int number, String name, LocalDateTime lastSeen)` (`lastSeen` null until its first sync)
  - `SyncClient(Database, ChangeApplier, ChangeLog, SettingsRepository, Clock, InetSocketAddress findAt)`: `static int join(Database db, Clock clock, String address, String typedKey, String counterName)` (returns the new counter number), `SyncStatus syncOnce()`
  - `record SyncStatus(boolean connected, LocalDateTime lastContact, int unsentBills, String problem)` (`problem` is `""` when connected)
  - `final class CounterFinder`: `static List<FoundMain> find(InetSocketAddress target, Duration wait)`; `record FoundMain(String shopName, String address, int port)`
  - Settings keys kept on each counter: `counter.shop_key`, `counter.main_address` (`host:port`), `sync.pulled_seq`, `sync.pushed_seq`, `sync.last_contact`

- [ ] **Step 1: Write the failing tests**

```java
// ShopKeyTest
String k = ShopKey.generate();
assertThat(k).matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{16}").isNotEqualTo(ShopKey.generate());
assertThat(ShopKey.display("ABCDEFGHJKLMNPQR")).isEqualTo("ABCD-EFGH-JKLM-NPQR");
assertThat(ShopKey.normalize(" abcd efgh-jklm npqr ")).isEqualTo("ABCDEFGHJKLMNPQR");
assertThatThrownBy(() -> ShopKey.normalize("ABCD-EFGH")).hasMessage("The shop key has 16 letters and digits");
assertThatThrownBy(() -> ShopKey.normalize("ABCD-EFGH-JKLM-NPQ0")).hasMessage("The shop key has 16 letters and digits");
SecretKey key = ShopKey.derive("ABCDEFGHJKLMNPQR");
assertThat(key.getEncoded()).hasSize(32).isEqualTo(ShopKey.derive("ABCDEFGHJKLMNPQR").getEncoded());
byte[] sealed = Sealed.seal(key, "sync", "Ravi Kumar".getBytes(UTF_8));
assertThat(new String(sealed, ISO_8859_1)).doesNotContain("Ravi");
assertThat(new String(Sealed.open(key, "sync", sealed), UTF_8)).isEqualTo("Ravi Kumar");
assertThatThrownBy(() -> Sealed.open(ShopKey.derive("BCDEFGHJKLMNPQRS"), "sync", sealed))
    .isInstanceOf(WrongKeyException.class).hasMessage("Wrong shop key");
assertThatThrownBy(() -> Sealed.open(key, "join", sealed)).isInstanceOf(WrongKeyException.class);

// SyncTest (@TempDir dir). Before each: main = new TestShop(1, CLOCK); shop name "SAI MEDICALS";
// key = ShopKey.generate(), stored with main.settings.put("counter.shop_key", key);
// main.importInvoice("INV-1", DOLO_CSV); server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
// server.start(0, 0); addr = "127.0.0.1:" + server.port(); c2db = Database.open(dir.resolve("c2.db")).
// joinC2() = SyncClient.join(c2db, CLOCK, addr, ShopKey.display(key).toLowerCase(), "Counter by the door"),
// then c2 = new TestShop(c2db, CLOCK) and client = new SyncClient(c2.db, c2.applier, c2.log, c2.settings, CLOCK,
// new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort())). After each: server.stop().
@Test void counterJoinsWithACopyOfTheShop() {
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
  assertThat(new DraftBook(c2.db, c2.products, c2.batches, CLOCK).open()).isEmpty();   // open bills stay on their counter
  assertThat(server.counters()).containsExactly(new CounterInfo(2, "Counter by the door", null));
}
@Test void billsAndStockFlowBothWays() {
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
}
@Test void keepsBillingWhileMainIsDownAndFindsItAgain() throws Exception {
  joinC2();
  server.stop();
  c2.sell(c2.dolo(), 10); c2.sell(c2.dolo(), 10);
  SyncStatus down = client.syncOnce();
  assertThat(down.connected()).isFalse();
  assertThat(down.problem()).isEqualTo("Main counter not reachable");
  assertThat(down.unsentBills()).isEqualTo(2);
  server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
  server.start(0, 0);                                    // the main PC came back on a new address
  client = new SyncClient(c2.db, c2.applier, c2.log, c2.settings, CLOCK,
      new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()));
  assertThat(client.syncOnce().unsentBills()).isZero();
  assertThat(main.bills.billsOn(TODAY)).hasSize(2);
  assertThat(c2.settings.get("counter.main_address", "")).isEqualTo("127.0.0.1:" + server.port());
}
@Test void joiningIsRefusedWithAReason() throws Exception {
  assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, "ABCD", "C")).hasMessage("The shop key has 16 letters and digits");
  assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, ShopKey.generate(), "C"))
      .isInstanceOf(WrongKeyException.class).hasMessage("Wrong shop key");
  int closed; try (ServerSocket s = new ServerSocket(0)) { closed = s.getLocalPort(); }
  assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, "127.0.0.1:" + closed, key, "C"))
      .hasMessage("No main counter at 127.0.0.1:" + closed);
  for (int n = 2; n <= 9; n++) { int k = n; main.db.inTransaction(c -> c.createStatement().executeUpdate(
      "INSERT INTO counters VALUES (" + k + ", 'C', '2026-12-17T14:00:00', NULL)")); }
  assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, key, "C")).hasMessage("This shop already has 9 counters");
  assertThat(new SettingsRepository(c2db, CLOCK).counterRole()).isEqualTo(CounterRole.STANDALONE);
}
@Test void aPcWithBillsCannotJoin() {
  TestShop used = new TestShop(c2db, CLOCK);
  used.importInvoice("INV-9", DOLO_CSV); used.sell(used.dolo(), 10);
  assertThatThrownBy(() -> SyncClient.join(c2db, CLOCK, addr, key, "C"))
      .hasMessage("This PC already has bills. Join from a fresh install.");
}
@Test void findsTheMainCounterOnTheNetwork() {
  assertThat(CounterFinder.find(new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()),
      Duration.ofMillis(500))).containsExactly(new FoundMain("SAI MEDICALS", "127.0.0.1", server.port()));
}
```

- [ ] **Step 2: Run** `mvn -q -pl core test -Dtest='ShopKeyTest,SyncTest'`. Expected: compilation failure.

- [ ] **Step 3: Implement.**
  - `ShopKey`: 16 characters from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789` with `SecureRandom`. `normalize` upper-cases and drops spaces and `-`, then requires 16 characters from that alphabet (else `IllegalArgumentException`). `derive`: `PBKDF2WithHmacSHA256`, salt `medbilling-shop-key-v1` (UTF-8), 120 000 iterations, 256 bits, as an `AES` key. Deriving takes about 0.1 s, so server and client derive once per key and keep the result.
  - `Sealed`: a random 12-byte nonce followed by `AES/GCM/NoPadding` output (128-bit tag), with `purpose` as associated data. An `AEADBadTagException` or a body too short becomes `WrongKeyException`.
  - Wire format: every request is a `POST` whose body is sealed JSON (UTF-8). A successful reply is sealed with the matching purpose; a refusal is plain text with a status code: 403 `Wrong shop key`, 409 for the other messages below. Each request carries `"schema": db.schemaVersion()`; a different version gets 409 `Update this counter to the same version as the main counter`.

    | Path | Purpose (request / reply) | Request | Reply |
    |---|---|---|---|
    | `/join` | `join` / `join-reply` | `{name, schema}` | `{number}`: the smallest free number 2–9, saved in `counters` with `joined_at`; none free → 409 `This shop already has 9 counters` |
    | `/snapshot` | `snapshot` / `snapshot-reply` | `{counter, schema}` | the bytes of `Backups.backupNow` into a temporary folder (deleted after); 403 if the counter isn't in `counters` |
    | `/sync` | `sync` / `sync-reply` | `{counter, schema, after, changes}` | applies `changes` in order, sets the counter's `last_seen`, then reads up to 500 log entries above `after`: `{changes (without the asking counter's own), upTo (seq of the last entry read, or after), more (500 read)}` |

  - `SyncServer.start`: `com.sun.net.httpserver.HttpServer` on all addresses with a two-thread executor, and a daemon thread answering discovery on a `DatagramSocket` at `discoveryPort`: to the datagram `MEDBILLING-FIND` it replies `MEDBILLING-MAIN|<shop name>|<http port>`. The key is read from `counter.shop_key` on every request, so a changed key applies at once. `stop` closes both and is safe to call twice.
  - `CounterFinder.find` sends `MEDBILLING-FIND` to `target` (with broadcast enabled) and collects replies until `wait` is over, one `FoundMain` per address; the address is the reply's source address.
  - `SyncClient.join`, in order, changing nothing on this PC until the snapshot is in hand: `normalize` the key; refuse if `bills` has any row; `/join` (connection refused or timed out → `No main counter at <address>`; an address without `:port` means port 47800); `/snapshot`; write it to a temporary file and `db.restoreFrom(file)`. Then, in one transaction: delete `drafts` and `draft_lines`; delete settings whose key starts with `printer.`, `ui.`, `counter.` or `sync.`; set `counter.number`, `counter.role` = `JOINED`, `counter.main_address` (with port), `counter.shop_key`, both `sync.*_seq` to `ChangeLog.lastSeq()`, and `sync.last_contact` to now. The app must build its services again over the database after this (Task 23).
  - `SyncClient.syncOnce`: unless the role is `JOINED`, return `new SyncStatus(true, null, 0, "")`. Otherwise call `/sync` with this counter's own changes above `sync.pushed_seq` (`madeBy`, 500 at a time) and `after` = `sync.pulled_seq`. On a reply: apply its changes in order, then save `sync.pulled_seq` = `upTo`, `sync.pushed_seq` = the last seq sent and `sync.last_contact` = now; repeat while the reply says `more` or 500 changes were sent. `java.net.http.HttpClient` with a 2 s connect timeout and 10 s request timeout. When the main can't be reached: run `CounterFinder.find(findAt, 500 ms)`, and try `/sync` at each main found; the first that accepts this shop key becomes `counter.main_address`. If none does: `SyncStatus(false, last contact, own bill changes above sync.pushed_seq, "Main counter not reachable")`. A 403 gives problem `Wrong shop key`; another 409 gives its message.

- [ ] **Step 4: Run** the same command, then `mvn -q -pl core test`. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Let counters join a main counter and sync over the shop network, sealed with the shop key"
```

---

### Task 23: Counters in Settings, joining and the sync loop

**Files:**
- Create: `desktop/src/main/java/com/medbilling/desktop/{CounterControl,CountersPane,JoinDialog}.java`
- Modify: `Services` (two fields), `SettingsPane` (Counters group), `MedBillingApp` (main counter server, sync loop, rebuild after joining), `SettingsPaneTest` (new constructor)
- Test: `desktop/src/test/java/com/medbilling/desktop/{FakeCounterControl,CountersPaneTest,JoinDialogTest}.java`

**Interfaces:**
- Consumes: `Services`, `MainView`, `Theme` (Task 16); `SettingsPane` (Task 19); `SettingsRepository`, `CounterRole`, `ChangeLog` (Task 20); `ChangeApplier`, `TestShop` (Task 21); `ShopKey`, `SyncServer`, `SyncClient`, `SyncStatus`, `CounterInfo`, `CounterFinder`, `FoundMain`, `SyncException` (Task 22)
- Produces:
  - `Services` gains `ChangeLog changes` and `ChangeApplier applier` (last two components; `create` builds them)
  - `interface CounterControl { void startMain() throws IOException; void stopMain(); List<CounterInfo> counters(); void joined(); }`
  - `CountersPane extends VBox`: `CountersPane(Services, CounterControl, InetSocketAddress findAt)`; ids `allowJoinToggle` (`CheckBox`), `shopKeyLabel`, `copyShopKeyButton`, `changeShopKeyButton`, `countersList` (`ListView<String>`), `joinButton`, `counterInfo`, `mainAddressField`, `shopKeyField`, `saveCounterButton`, `countersMessage`
  - `JoinDialog extends VBox`: `JoinDialog(Database db, Clock clock, Executor background, InetSocketAddress findAt, Runnable onJoined)`; ids `foundMains` (`ListView<FoundMain>`), `searchAgainButton`, `joinAddressField`, `joinKeyField`, `counterNameField`, `joinOkButton`, `joinMessage`
  - `SettingsPane(Services, CounterControl, InetSocketAddress findAt)` replaces Task 19's constructor; `MedBillingApp.buildMainView(Services, CounterControl, InetSocketAddress findAt)` replaces Task 16's
  - `MedBillingApp implements CounterControl`; it passes itself and `255.255.255.255:47801` to `buildMainView`
  - `public final class FakeCounterControl implements CounterControl` (test code): public fields `boolean started`, `boolean stopped`, `boolean joined`, `List<CounterInfo> counters` (returned by `counters()`; empty by default)

- [ ] **Step 1: Write the failing tests**

```java
// CountersPaneTest extends ApplicationTest: seeded services; control = new FakeCounterControl() with
// counters = List.of(new CounterInfo(2, "Counter by the door", LocalDateTime.of(2026, 12, 17, 14, 0)));
// findAt = loopback:9 (nothing answers); keeps `stage`; shows new CountersPane(services, control, findAt) in a 900 × 700 scene
@Test void turningOnJoiningMakesThisTheMainCounterAndShowsTheKey() {
  clickOn("#allowJoinToggle");
  assertThat(control.started).isTrue();
  assertThat(services.settings().counterRole()).isEqualTo(CounterRole.MAIN);
  String shown = lookup("#shopKeyLabel").queryLabeled().getText();
  assertThat(shown).matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}");
  assertThat(services.settings().get("counter.shop_key", "")).isEqualTo(ShopKey.normalize(shown));
  assertThat(lookup("#countersList").queryListView().getItems())
      .containsExactly("Counter 2 · Counter by the door · last seen 2:00 pm");
  assertThat(lookup("#joinButton").query().isVisible()).isFalse();
  clickOn("#copyShopKeyButton");
  assertThat(WaitForAsyncUtils.waitForAsyncFx(2000, () -> Clipboard.getSystemClipboard().getString())).isEqualTo(shown);
}
@Test void changingTheKeyMakesANewOne() {
  clickOn("#allowJoinToggle");
  String before = lookup("#shopKeyLabel").queryLabeled().getText();
  clickOn("#changeShopKeyButton"); clickOn("OK");
  assertThat(lookup("#shopKeyLabel").queryLabeled().getText()).isNotEqualTo(before);
}
@Test void turningOffStopsTheMainCounter() {
  clickOn("#allowJoinToggle");
  clickOn("#allowJoinToggle"); clickOn("OK");
  assertThat(control.stopped).isTrue();
  assertThat(services.settings().counterRole()).isEqualTo(CounterRole.STANDALONE);
}
@Test void joinedCounterShowsItsNumberAndCanTakeANewKey() {
  interact(() -> {
    services.settings().setCounter(2, CounterRole.JOINED);
    services.settings().put("counter.main_address", "192.168.1.10:47800");
    stage.getScene().setRoot(new CountersPane(services, control, findAt));
  });
  assertThat(lookup("#counterInfo").queryLabeled().getText()).isEqualTo("This is counter 2. Main counter: 192.168.1.10:47800");
  assertThat(lookup("#allowJoinToggle").query().isVisible()).isFalse();
  clickOn("#shopKeyField").write("abcd-efgh-jklm-npqr");
  clickOn("#saveCounterButton");
  assertThat(services.settings().get("counter.shop_key", "")).isEqualTo("ABCDEFGHJKLMNPQR");
  assertThat(lookup("#countersMessage").queryLabeled().getText()).isEqualTo("Saved");
}
// JoinDialogTest extends ApplicationTest (@TempDir dir): main = new TestShop(1, CLOCK) named "SAI MEDICALS" with a
// key and a SyncServer started on (0, 0), stopped after each test; db = Database.open(dir.resolve("c.db")); shows
// new JoinDialog(db, CLOCK, Runnable::run, <loopback, server.discoveryPort()>, () -> joined = true)
@Test void findsTheMainAndJoinsWithTheKey() throws Exception {
  ListView<FoundMain> found = lookup("#foundMains").queryListView();
  WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS, () -> !found.getItems().isEmpty());
  clickOn(lookup("#foundMains .list-cell").nth(0).queryAs(Node.class));
  assertThat(lookup("#joinAddressField").queryTextInputControl().getText()).isEqualTo("127.0.0.1:" + server.port());
  clickOn("#joinKeyField").write(ShopKey.display(key));
  clickOn("#counterNameField").write("Counter by the door");
  clickOn("#joinOkButton");
  WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> joined);
  assertThat(new SettingsRepository(db, CLOCK).counterNumber()).isEqualTo(2);
}
@Test void wrongKeyIsShown() {
  clickOn("#joinAddressField").write("127.0.0.1:" + server.port());
  clickOn("#joinKeyField").write(ShopKey.display(ShopKey.generate()));
  clickOn("#joinOkButton");
  assertThat(lookup("#joinMessage").queryLabeled().getText()).isEqualTo("Wrong shop key");
  assertThat(joined).isFalse();
}
```

- [ ] **Step 2: Run** `xvfb-run -a mvn -q -pl desktop -am verify -Dtest='CountersPaneTest,JoinDialogTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compilation failure.

- [ ] **Step 3: Implement.**
  - `CountersPane` shows one of three faces, chosen by `counterRole()` when it is built:
    - Standalone: `allowJoinToggle` "Let other counters join" (off), a line "Other PCs in this shop can bill from the same stock.", and `joinButton` "Join a main counter".
    - Main: the toggle on; `shopKeyLabel` (Mono, the key in `display` form) with `copyShopKeyButton` "Copy" (puts the displayed key on the clipboard, message `Copied`) and `changeShopKeyButton` "Change key" (asks "Make a new shop key? Every other counter stops syncing until it is given the new key." and, on OK, stores a new key); `countersList` shows `control.counters()` as `Counter <n> · <name> · last seen <h:mm am>` (or `· not seen yet`), refreshed every 5 s while showing; with none it shows `No other counters yet`. `joinButton` is hidden.
    - Joined: `counterInfo` `This is counter <n>. Main counter: <address>`, `mainAddressField` and `shopKeyField` (both prefilled; the key shown in display form) and `saveCounterButton` "Save", which checks the key with `ShopKey.normalize` (its message on failure), stores both and shows `Saved`. The toggle and `joinButton` are hidden.
  - Turning the toggle on: generate and store a key if there is none, `setCounter(1, MAIN)`, `control.startMain()`; if that throws, show `Could not open port 47800: <message>`, turn the toggle back off and set `STANDALONE`. Turning it off asks "Other counters will stop getting changes until this is turned on again." and, on OK, calls `stopMain()` and sets `STANDALONE`.
  - `joinButton` opens a modal `Stage` titled "Join a main counter" holding a `JoinDialog` whose `onJoined` closes it and calls `control.joined()`.
  - `JoinDialog`: on open and on `searchAgainButton` ("Search again") it runs `CounterFinder.find(findAt, 2 s)` on `background` and lists each `FoundMain` as `<shop name> (<address>)`, or `No main counter found. Type its address below.` Clicking one fills `joinAddressField` with `address:port`. `counterNameField` has prompt text `e.g. Counter by the door`; blank means `Counter`. `joinOkButton` ("Join", `primary`) runs `SyncClient.join` on `background`; a `SyncException` (or a key format error) shows its message in `joinMessage` (red); success calls `onJoined` on the FX thread.
  - `SettingsPane` gets a fifth group, Counters, holding a `CountersPane`. `SettingsPaneTest` builds it with a `FakeCounterControl` and loopback:9.
  - `MedBillingApp`: `start` builds everything through one method `showApp()` (services, main view, scene root, status). If the role is `MAIN` it calls `startMain()`. If `JOINED` it starts a single daemon `ScheduledExecutorService` running `syncOnce()` every 5 s and passing the result to the FX thread for the status (Task 24). `startMain` creates `SyncServer` on ports 47800 and 47801; `stopMain` stops it. `joined()` stops any server, calls `showApp()` again over the same database (the screens and search must be rebuilt from the copied data) and starts the sync loop. `stop()` stops the server and the loop before the backup.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add desktop
git commit -m "Add counters settings, joining a main counter and the sync loop"
```

---

### Task 24: What each counter shows

**Files:**
- Create: `desktop/src/main/java/com/medbilling/desktop/StatusText.java`
- Modify: `MedBillingApp` (status text), `SettingsPane` (shop details read-only on a joined counter), `BillsPane` (Counter column), `StockInPane` (joined counters send stock-in to the main counter)
- Test: `desktop/src/test/java/com/medbilling/desktop/StatusTextTest.java`; add one test each to `SettingsPaneTest`, `BillsPaneTest`, `StockInPaneTest`

**Interfaces:**
- Consumes: `MainView.setStatus` (Task 16); `StockInPane` (Task 18); `BillsPane`, `SettingsPane` (Task 19); `BillNumbers.counterOf`, `CounterRole` (Task 20); `SyncStatus` (Task 22); `CounterControl.counters` (Task 23)
- Produces: `final class StatusText`: `static String of(CounterRole role, int counterNumber, int joinedCounters, SyncStatus sync, LocalDateTime lastBackup, LocalDate today)` (`sync` is null before the first sync); new ids `shopDetailsNote` (Settings), `stockInMainOnly` (Stock in); bills table cells in the Counter column carry style class `counter-cell`

- [ ] **Step 1: Write the failing tests**

```java
// StatusTextTest (plain JUnit); at(h, m) = TODAY at that time, yesterday(h, m) = 2026-12-16 at that time
assertThat(StatusText.of(STANDALONE, 1, 0, null, at(9, 12), TODAY)).isEqualTo("Backed up today at 9:12 am");
assertThat(StatusText.of(STANDALONE, 1, 0, null, yesterday(18, 5), TODAY)).isEqualTo("Backed up 16 Dec, 6:05 pm");
assertThat(StatusText.of(MAIN, 1, 2, null, at(9, 12), TODAY)).isEqualTo("Main counter · 2 counters joined");
assertThat(StatusText.of(MAIN, 1, 1, null, at(9, 12), TODAY)).isEqualTo("Main counter · 1 counter joined");
assertThat(StatusText.of(MAIN, 1, 0, null, at(9, 12), TODAY)).isEqualTo("Main counter · No counters joined yet");
assertThat(StatusText.of(JOINED, 2, 0, null, at(9, 12), TODAY)).isEqualTo("Counter 2");
assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(true, at(14, 0), 0, ""), at(9, 12), TODAY))
    .isEqualTo("Counter 2 · In sync");
assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(false, at(10, 40), 3, "Main counter not reachable"), at(9, 12), TODAY))
    .isEqualTo("Main counter not reachable since 10:40 am. Billing continues. 3 bills to send.");
assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(false, yesterday(18, 5), 1, "Main counter not reachable"), at(9, 12), TODAY))
    .isEqualTo("Main counter not reachable since 16 Dec, 6:05 pm. Billing continues. 1 bill to send.");
assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(false, at(10, 40), 0, "Main counter not reachable"), at(9, 12), TODAY))
    .isEqualTo("Main counter not reachable since 10:40 am. Billing continues.");
assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(false, at(10, 40), 0, "Wrong shop key"), at(9, 12), TODAY))
    .isEqualTo("Counter 2 · Wrong shop key. Enter the new key in Settings › Counters.");
// SettingsPaneTest (keeps `stage`, `control` and `findAt` from Task 23)
@Test void shopDetailsAreReadOnlyOnAJoinedCounter() {
  interact(() -> { services.settings().setCounter(2, CounterRole.JOINED); stage.getScene().setRoot(new SettingsPane(services, control, findAt)); });
  assertThat(lookup("#shopName").query().isDisabled()).isTrue();
  assertThat(lookup("#draftExpiryMinutes").query().isDisabled()).isTrue();
  assertThat(lookup("#shopDetailsNote").queryLabeled().getText()).isEqualTo("Shop details are changed on the main counter.");
  long before = services.changes().lastSeq();
  clickOn("#largeText"); clickOn("#saveSettingsButton");
  assertThat(services.changes().lastSeq()).isEqualTo(before);
}
// BillsPaneTest
@Test void counterColumnShowsWhereEachBillWasMade() {
  TableView<Bill> table = lookup("#billsTable").queryTableView();
  assertThat(table.getColumns()).extracting(TableColumnBase::getText).doesNotContain("Counter");
  interact(() -> { services.settings().setCounter(1, CounterRole.MAIN); pane.refresh(); });
  assertThat(table.getColumns()).extracting(TableColumnBase::getText).contains("Counter");
  assertThat(lookup("#billsTable .counter-cell").queryLabeled().getText()).isEqualTo("Main");
}
// StockInPaneTest (keeps `stage`)
@Test void joinedCounterSendsStockInToTheMainCounter() {
  interact(() -> { services.settings().setCounter(2, CounterRole.JOINED); stage.getScene().setRoot(new StockInPane(services)); });
  assertThat(lookup("#stockInMainOnly").queryLabeled().getText())
      .isEqualTo("Stock-in is done on the main counter. New stock reaches this counter within seconds.");
  assertThat(lookup("#importButton").tryQuery()).isEmpty();
}
```

- [ ] **Step 2: Run** `xvfb-run -a mvn -q -pl desktop -am verify -Dtest='StatusTextTest,SettingsPaneTest,BillsPaneTest,StockInPaneTest' -Dsurefire.failIfNoSpecifiedTests=false`. Expected: the new tests fail.

- [ ] **Step 3: Implement.**
  - `StatusText`: times are `h:mm a` in lower case; a day other than `today` is written `d MMM, h:mm a`. `MedBillingApp` replaces its Task 16 status with `StatusText.of`, updated after each sync, every 30 s on the main counter (from `counters().size()`), and after each backup.
  - `SettingsPane(Services, CounterControl, InetSocketAddress findAt)`: on a joined counter the Shop fields and `draftExpiryMinutes` are disabled, with `shopDetailsNote` above them. Save then reads the shop details again with `load()` at that moment and stores them unchanged with this counter's printers, so a name that just arrived from the main counter is never overwritten and nothing shared is logged.
  - `BillsPane`: `refresh()` also adds or removes a Counter column (header `Counter`, cell `Main` for counter 1, else the number, from `BillNumbers.counterOf`) depending on whether the role is `STANDALONE`. It also refreshes each time it is put on screen (its `sceneProperty` becomes non-null), so bills from other counters show up.
  - `StockInPane`: on a joined counter its whole content is the `stockInMainOnly` label (style class `hint`), and none of the stock-in controls are built.

- [ ] **Step 4: Run** the same command. Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add desktop
git commit -m "Show each counter's sync state and keep shop details and stock-in on the main counter"
```

---

### Task 25: Packaging, CI and README

**Files:**
- Modify: `desktop/pom.xml` (shade plugin; javafx-swing in test scope), `desktop/src/main/java/com/medbilling/desktop/MedBillingApp.java` (`--smoke-test`), `README.md`
- Create: `.github/workflows/build.yml`, `desktop/src/test/java/com/medbilling/desktop/ScreenshotsTest.java`

**Interfaces:**
- Consumes: the whole app
- Produces: `desktop/target/dist/medbilling.jar` (runnable, main class `com.medbilling.desktop.Main`); a Windows app folder built by CI

- [ ] **Step 1: Add packaging.** The shade plugin runs at `package` and writes `desktop/target/dist/medbilling.jar` with manifest main class `com.medbilling.desktop.Main`. `MedBillingApp`: when the raw parameters contain `--smoke-test`, exit 2 seconds after the window is shown (`PauseTransition`, then `Platform.exit()`).

- [ ] **Step 2: Run the smoke test.**

```bash
mvn -q -DskipTests package && H=$(mktemp -d) && xvfb-run -a java -Dmedbilling.home=$H -jar desktop/target/dist/medbilling.jar --smoke-test; echo "exit=$?"; ls $H $H/backups
```

Expected: `exit=0`; `$H` holds `medbilling.db` and `backups/`, and `backups` holds `medbilling-<today>.db`.

- [ ] **Step 3: Look at every screen.** `ScreenshotsTest extends ApplicationTest` runs only with `-Dscreenshots=<folder>` (`@EnabledIfSystemProperty(named = "screenshots", matches = ".+")`). It builds `MedBillingApp.buildMainView` over `TestData.seededDb()` (with a `FakeCounterControl`) in a 1366 × 768 scene, fills the billing screen like the mockup (customer Ravi Kumar 9848012345; DOLO 2 packs, CEFIX 1 pack, COFREX 1; a second open bill), and saves `billing.png`, `billing-large.png` (Large text), `billing-search.png` (with `dolo` typed), `stock-in.png` (with the Task 18 CSV loaded), `bills.png` (one saved bill selected), `settings.png` and `counters.png` (Settings scrolled to Counters with joining turned on), using `scene.snapshot` and `SwingFXUtils` + `ImageIO`.

```bash
xvfb-run -a mvn -q -pl desktop -am verify -Dtest=ScreenshotsTest -Dsurefire.failIfNoSpecifiedTests=false -Dscreenshots=$PWD/desktop/target/screenshots && ls desktop/target/screenshots
```

Expected: seven PNGs. Open each one and compare it with the mockup and the spec's Look and feel section. Fix, before going on: text cut off or overlapping, numbers not lined up on the right, a ₹ shown as a box, a control under 44 px tall, a button with only a key and no words, or anything needing a scroll on `billing.png`. Send the PNGs with the final report.

- [ ] **Step 4: Write `.github/workflows/build.yml`.** On push and pull request:
  - Job `test` (ubuntu-latest): checkout, setup-java Temurin 21 with Maven cache, `xvfb-run -a mvn -B verify`.
  - Job `windows-app` (windows-latest, needs `test`): `mvn -B -DskipTests package`, then `jpackage --type app-image --name MedBilling --input desktop/target/dist --main-jar medbilling.jar --main-class com.medbilling.desktop.Main --dest out`. Zip `out/MedBilling` and upload it as artifact `MedBilling-windows`.

- [ ] **Step 5: Rewrite `README.md`.** Cover what the app does (one paragraph), how to run it (`mvn -DskipTests package`, then `java -jar desktop/target/dist/medbilling.jar`), how to test (`xvfb-run -a mvn verify` on Linux, `mvn verify` on Windows), where data and backups live, the invoice files accepted (CSV, `.xlsx` and `.xls`; the column alias list from Task 7), setting up more than one counter (turn on "Let other counters join" on the main PC; on each other PC, a fresh install, then "Join a main counter" with the shop key; Windows asks once whether to allow the app on networks: choose Private networks; the app uses TCP port 47800 and UDP port 47801 on the shop network only), and the keyboard shortcuts (F1, F2, F4, F5, F6, F8, Ctrl+F8, F9, F10, Del, Esc, Ctrl+1…9, Ctrl+Tab), noting that each one is also a button on screen, and the font licence (SIL OFL, in `desktop/src/main/resources/fonts`).

- [ ] **Step 6: Run the full suite** `xvfb-run -a mvn -q verify`. Expected: BUILD SUCCESS, all tests pass.

- [ ] **Step 7: Commit**

```bash
git add desktop/pom.xml desktop/src README.md .github
git commit -m "Package runnable app, add CI with Windows build, document usage"
```
