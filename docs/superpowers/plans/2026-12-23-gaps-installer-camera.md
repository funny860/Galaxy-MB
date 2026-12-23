# Open gaps, a proper install, and the camera — design and plan

> For agentic workers: each workstream below is self-contained and runs on its own branch; the
> integrator merges them. Read "Decisions" and "Conventions" first, then only your workstream.

**Goal:** close the six gaps left out of the first counter app (payment mode, day-end report, item
editing, stock corrections, typing a bill in by hand, logins), make the app installable on a shop PC,
and add the camera: reading barcodes and QR codes with a webcam and recognising a pack from a photo.

**Spec it extends:** `docs/superpowers/specs/2026-12-17-medical-store-billing-design.md` (part 1 and the
part 3 notes on cameras). The user asked for this round without further questions, so every choice
below is a decision made on their behalf and is reported back to them.

## Decisions

1. **Payment mode.** Cash (default), UPI or Card, one per bill. Chosen on the bill beside Save; printed
   on the receipt ("Paid by UPI"); stored with the bill and synced with it. No split payments.
2. **Day-end report.** Part of the Bills screen: a "Day end" view for the chosen day with bill count,
   total collected by payment mode, by counter and by staff member, GST by slab (taxable value and GST),
   discount given, and cancelled bills (count and amount, not in the totals). Print it on the receipt
   printer and export it as CSV (UTF-8 with BOM so Excel shows ₹ and names).
3. **Items screen** (new rail entry, key F7). Search the shop's items; filter: all, stock below zero,
   expired with stock left. Edit generic name, manufacturer, HSN, GST, schedule and default discount.
   Name and pack size are not editable: they are how invoices find the item. Barcodes linked to the
   item are listed and can be unlinked. Batches are listed with stock, MRP and expiry.
4. **Stock corrections.** On a batch in the Items screen: "Correct stock" with the new count, or a
   number to take off, and a reason (Damaged, Expired, Count correction, Returned to distributor,
   Other) and an optional note. Saved as a delta, synced, and listed as the batch's history.
5. **Typing a bill in by hand.** On Stock in, "Type the bill" opens a form to add rows one at a time
   (item name, pack, batch, expiry, quantity, free, MRP, rate, GST, HSN). The rows go through the same
   parser, preview and import as a file, so the checks and messages are the same.
6. **Logins.** Off until an owner is added. Settings → Staff: name, a 4-digit PIN, role Owner or Staff.
   Once an owner exists, the app asks who is at the counter (tap your name, type your PIN) at start and
   after "Lock" on the rail. Staff can bill, stock in and see bills. Only owners can change settings and
   staff, cancel bills, edit items and correct stock. Each bill keeps who made it. PINs are stored as
   salted PBKDF2 hashes and synced so every counter knows the staff. The last owner cannot be removed.
   `--reset-staff` on the command line removes all staff (logins off again) for a shop locked out; anyone
   with that access to the PC can already read the data file.
7. **Camera reading codes.** A webcam is used through OpenCV (`org.openpnp:opencv` 4.9.0-0). In Billing,
   a camera button opens a live preview beside the scan box. Every frame is read with ZXing for EAN-13,
   EAN-8, UPC-A, Code 128, QR and Data Matrix; a code read goes through exactly the same path as a
   scanner (`ScanResolver`, link-once for unknown codes, GS1 batch and expiry). The same code is not
   added again until it has been out of view for 1.5 seconds. Settings → Camera chooses which camera.
8. **Recognising a pack.** "What is this?" on the camera panel takes a picture and matches it against
   photos of packs the shop has taught (OpenCV ORB features, ratio test, RANSAC homography inliers).
   Up to three items are suggested with how well each matched; nothing is added until the pharmacist
   taps one (the spec: a wrong match is a patient-safety problem). "Teach this pack" saves the picture
   for an item picked by search. Photos are stored as JPEG at most 640 px wide and synced. Loose tablets
   are not identified: that needs a trained model and verified data, and a guess is unsafe.
9. **Phone as a camera** waits for a later round.
10. **Installer.** CI builds a Windows `.msi` with jpackage and WiX 3 (Start menu and desktop shortcut,
    fixed upgrade code so a new version replaces the old one, data kept in `%APPDATA%\MedBilling`),
    alongside the existing zip. App version 0.2.0.
11. **Sync version.** Counters send `X-MedBilling-Sync: 2` on every request. A main counter refuses any
    other version, and a counter shows "Counter software versions differ. Update every counter to the
    same MedBilling version." Counters from before this round send nothing and are refused the same way.
12. **One copy per PC.** The app takes a lock on its data folder at start; a second copy says
    "MedBilling is already open on this PC." and exits.

## Conventions (every workstream)

- Money in paise (`Money`), percentages in basis points, time from the injected `Clock`, ids are UUIDs.
- Anything another counter must see is written with `ChangeLog.record(...)` in the same transaction,
  and applied by a new `case` in `ChangeApplier` (upserts check `isLatest`; deltas apply once). Add a
  sync test for every new change kind.
- New tables come in a new migration file listed in `Database.MIGRATIONS`. Names are fixed per
  workstream so the merge is clean: A `db/V2__payments_and_staff.sql`, B `db/V3__stock_corrections.sql`,
  C `db/V4__pack_photos.sql`. On a workstream branch, append only your own file.
- Screens: colours, sizes and fonts live in `app.css`; Java sets style classes. Popups and dialogs call
  `Theme.styleLike(...)`. Touch targets at least 2.75em (44 px). Text and numbers must not be cut at
  1366×768, also with Large text. Everything works with mouse or touch; keys are extras.
- TDD: write the test, watch it fail, make it pass. Tests: core `mvn -q -pl core test -Dtest=<Class>`;
  screens `xvfb-run -a mvn -q -pl desktop -am verify -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`;
  everything `xvfb-run -a mvn -q verify`. Finish with the whole suite green.
- Copy: plain sentence case, verbs on buttons ("Correct stock", not "OK"), errors say what to do.
- Commit in small steps with the session's attribution trailer. Do not push.

## Workstream A — payment mode, day-end report, logins

Files: `core/billing/*` (Bill, BillService), `core/print/ReceiptFormatter.java`, new `core/report/DayEnd*.java`,
new `core/staff/*` (Staff, StaffRepository, Pins), `core/sync/ChangeApplier.java` (kind `staff`),
`desktop/BillingPane.java`, `desktop/BillsPane.java` (Day end view), `desktop/SettingsPane.java` (Staff group),
new `desktop/LockScreen.java`, `desktop/MainView.java` (Lock button on the rail, owner-only screens),
`desktop/MedBillingApp.java` (`--reset-staff`), migration `V2__payments_and_staff.sql`
(`bills.payment_mode TEXT NOT NULL DEFAULT 'CASH'`, `bills.billed_by TEXT NOT NULL DEFAULT ''`, `staff` table).

Tests to add (at least): payment mode saved, synced and printed; day-end totals by mode, counter, staff and
GST slab, cancelled bills excluded and listed; day-end CSV starts with a BOM; PIN check right and wrong;
last owner cannot be removed; staff cannot open Settings or cancel a bill; lock screen appears only once an
owner exists; `staff` changes sync.

## Workstream B — Items screen, stock corrections, typing a bill in

Files: new `core/stock/StockCorrection*.java` (record, service, reasons), `core/catalog/ProductRepository.java`
(edit, listing with filters), `core/catalog/BarcodeRepository.java` (list and unlink, synced as change kind
`barcode-unlink`), `core/sync/ChangeApplier.java` (kinds `stock-correction`, `barcode-unlink`), new
`desktop/ItemsPane.java` (+ dialogs), `desktop/StockInPane.java` ("Type the bill"), registration of the Items
screen in `MedBillingApp`/`MainView` (F7), migration `V3__stock_corrections.sql`.

Tests to add (at least): edit saves and syncs, name/pack cannot change; correction by new count and by amount
to take off, reason kept, history listed, synced as a delta (two counters correcting the same batch both
count); below-zero and expired filters; unlinking a barcode makes it unknown again on every counter;
typed rows go through the same checks as a file (a bad expiry shows the same message) and import.

## Workstream C — camera, codes from the camera, recognising a pack

Files: parent and desktop `pom.xml` (`org.openpnp:opencv` 4.9.0-0; shade keeps only the natives for the OS
it is built on: a Maven profile per OS family excludes the others, and 32-bit and ARM ones are always
excluded), new `core/vision/*` (FrameDecoder with ZXing, PackPhotoRepository, PackMatcher with ORB +
RANSAC, `CodeDebounce`), `core/sync/ChangeApplier.java` (kind `pack-photo`, body has base64 JPEG),
new `desktop/CameraPanel.java`, `desktop/CameraSource.java` (interface; `OpenCvCamera` implementation;
tests use a fake that serves images), `desktop/BillingPane.java` (camera button that opens the panel;
codes go to the same handler as typed scans; recognition suggestions popup; "Teach this pack"),
`desktop/SettingsPane.java` (Camera group: choose camera 1–4, or none), migration `V4__pack_photos.sql`.

Tests to add (at least): QR, Data Matrix, EAN-13 and Code 128 decoded from generated images (ZXing writer),
also rotated and on a busy background; a GS1 Data Matrix from the camera bills the right batch;
debounce; matcher ranks the right item first for a pack photo scaled, rotated and lit differently, and
returns nothing above the threshold for an unrelated picture; photos sync; camera panel shows a clear
message when no camera opens; with the fake camera a code shown adds the line.

## Workstream D — install (integrator)

`.github/workflows/build.yml`: install WiX 3 with Chocolatey on the Windows job, `jpackage --type msi
--win-menu --win-shortcut --win-dir-chooser --win-upgrade-uuid <fixed> --app-version 0.2.0`, upload
`MedBilling-windows-installer`. `core/sync/SyncServer.java` and `SyncClient.java`: sync version header
(decision 11). New `desktop/AppLock.java`: one copy per PC (decision 12). README: install, camera, staff,
corrections, day end. Then merge A, B, C, run everything, final review.
