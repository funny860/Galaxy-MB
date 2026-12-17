# Medical Store Billing — Design

Date: 2026-12-17 · Status: draft for review

## Why

At an Indian medical store the pharmacist types every medicine into the bill: the
name, then the batch, expiry and MRP. A supermarket cashier just scans. Medicines
are harder for three reasons:

- many packs carry no barcode that the shop's software knows;
- strips are cut and sold loose, so the box's barcode isn't on what goes home;
- each line needs its batch, expiry and that batch's MRP, and some drugs need a
  register entry (patient and doctor) by law.

The goal: **a bill made as fast as a supermarket bill, without losing the records
a pharmacy must keep.**

Since August 2023 India's top 300 brands carry a QR code with batch and expiry
(Schedule H2). In June 2026 this was extended to vaccines, antimicrobials, cancer
and narcotic drugs, phased in (antimicrobials from July 2028). Those packs can be
billed from a scan alone; everything else needs the approach below.

## What the owner asked for

- **Offline first.** Billing must keep working when the internet is down.
- **Sync.** The owner can see the data from anywhere and update it at any time.
- **Devices.** Handheld scanners, cameras (QR codes and pictures), and a phone
  that can recognise strips and tablets.

## How pharmacists bill today (observed)

1. Type the customer's phone number.
2. Type each medicine's name, then its quantity.
3. Discounts differ per item: typed by hand, or applied automatically from a
   setting made when the stock was added.
4. Generate the bill.

The app keeps this order and removes the typing it can: a known phone fills in the
name, a scan replaces the name, and the discount comes from the item's setting.

## The product, in three parts

These are independent pieces, built in this order, each with its own design and plan:

1. **Counter billing app (offline)** — this document designs it in full.
   Handheld USB/Bluetooth scanners work from day one: they act as a keyboard,
   and 2D models also read the government QR code.
2. **Sync and remote access** — a cloud service that the counter app pushes to
   whenever it is online, and a web view where the owner checks sales, stock and
   expiry from a phone or laptop and edits items and prices.
3. **Cameras and phone** — webcam QR scanning at the counter, a phone on the
   shop's Wi-Fi acting as a scanner, and photo recognition of strips.

Order rationale: parts 2 and 3 both plug into the counter app's data and billing
screen, so it comes first.

## Part 1: Counter billing app

### Goals

- Bill a scannable pack in one scan: name, batch, expiry, MRP and GST are filled in.
- Packs with no code are billable by typing a few letters, misspellings included.
- A returning customer is recognised from the phone number alone.
- Discounts apply themselves from each item's setting and can be changed per line.
- Several customers can be served at once, each on their own open bill.
- Stock arrives from the distributor's invoice file, not by typing.
- Shops that want them can print stickers at stock-in for packs without a usable
  code. This is the shop's choice: it is off unless a label printer is set.
- Schedule H1/X register is kept automatically.
- Works with no internet, ever. Nothing in part 1 makes a network call.

### Non-goals (for part 1)

Sync, cameras, phones (parts 2–3). Customer returns of part of a bill, purchase
returns to distributors, accounting/ledgers, credit customers, multiple counters,
Excel (.xlsx) invoice files (save as CSV instead), reading handwritten prescriptions.

Worth adding next, because the bill now starts from the phone: **repeat a
customer's last bill** for regular (chronic) medicines, with one key press.

### Anti-goals (it fails if…)

- a printer problem stops a bill from being saved;
- expired stock can be billed;
- an H1/X drug can be billed without the register details;
- a bill's money doesn't add up exactly (amounts are whole paise, never floating point).

### The billing screen

```
 Open bills: [1. Ravi Kumar ₹163.00] [2. Walk-in ₹54.00] [+ New bill F2]
 Phone ▸ 98480 12345    Name ▸ Ravi Kumar (returning)
 Scan / type ▸ dolo_                       Qty ▸ 2
 ┌ DOLO 650 TAB          [140 TAB] ┐
 └ DOLONEX DT TAB        [ 30 TAB] ┘
 ────────────────────────────────────────────────────────────────────
 Item              Batch    Exp     Qty     MRP     Disc   Amount
 DOLO 650 TAB      DL4471   08/27   2x10    30.20   10%     54.36
 CEFIX 200 [H1]    CF0923   03/27   1x10   109.00    0%    109.00
 ────────────────────────────────────────────────────────────────────
 F4 qty · F8 line discount · Ctrl+F8 all lines · Del remove · F10 save
                                                    Total ₹163.00
```

**Customer first.** The bill opens on the phone field. Enter on a known number
fills in the name; on a new number the cursor moves to the name field, and the
name is remembered for next time. Enter on an empty phone skips straight to items
(walk-in customer).

**Items.** One field takes both scans and typing. On Enter:

1. If the text is a known code (shop sticker, linked barcode, GS1 code), one pack
   is added, from the batch the code names, else the earliest-expiring batch. The
   cursor stays in the field, ready for the next scan.
2. If it looks like a code but is unknown, a "link this code" box opens: pick the
   product once, and the code is remembered forever.
3. Otherwise it is a search; Enter picks the highlighted suggestion and the cursor
   jumps to the quantity box (pre-filled with one pack). Type `2` for two packs or
   `15t` for fifteen loose units, Enter, and the item is added.

Scanning the same batch again adds another pack to its line. F4 changes the
selected line's quantity. Each line's discount starts at the item's default
discount; F8 changes it for the selected line, Ctrl+F8 for every line. F10 saves
and prints. If the bill has H1 or X items, it first asks for patient and doctor
details.

**Several customers at once.** A bill stays open (a draft) until it is saved or
discarded, so the pharmacist can start a bill for the next customer while the first
one waits.

- **Starting and switching:** F2 starts another bill. Ctrl+Tab or Ctrl+1…9 switches
  between open bills, and each keeps its own customer, items, discounts and
  prescription details.
- **Shared stock:** a strip on one open bill counts as taken for the others, so two
  bills never promise the same stock. The message says so: "Out of stock (5 on
  other open bills)". The stock itself only goes down when a bill is saved.
- **Saving and discarding:** saving a bill closes it and shows the next open one.
  Esc on an empty scan field asks "Discard this bill?".
- **Power cuts:** open bills are kept on disk, so a power cut or restart doesn't
  lose them (within the time limit below). A bill left open from an earlier day
  shows its date.
- **Forgotten bills:** an open bill with no change for 1 hour is removed
  automatically, and its items count as available again. The time limit is a
  setting in minutes; 0 keeps open bills until they are saved or discarded. The
  check runs when the app starts and every minute after that.
- **Numbers and expiry:** a bill number is given only when a bill is saved, so open
  bills never leave gaps in the numbering. A batch that expired while its bill was
  open can't be saved.

### Stock-in

The distributor's CSV is loaded with the distributor name, invoice number and date.
The header row is found automatically (junk rows above it are fine) by matching
column names. Every row is checked; any error blocks the whole import and is shown
with its row number. Every row shows the item's default discount: items not seen
before start at 0% and the pharmacist sets it, together with generic name and
schedule (H/H1/X), before importing. Changing the discount on an existing item's
row changes that item's default for future bills. If the shop uses stickers (a
label printer is set in Settings), a "Print stickers" button appears after import
and prints them for the new batches of items that have no linked barcode. Nothing
prints on its own, and shops without a label printer never see the button.

### Rules

| Topic | Rule |
|---|---|
| Money | Whole paise (`long`). Amounts round half up. |
| Line amount | `MRP per pack × units ÷ pack size` |
| Discount | A % per line, 0–100. It starts at the item's default discount (set at stock-in). Discount is taken off the line amount before GST is worked out. |
| Customer | Optional. Phone is 10 digits (spaces, `+91` and a leading `0` are dropped). One name per phone; the latest name typed wins. |
| GST | Prices include GST. `taxable = net × 100 ÷ (100 + rate)`, the rest is GST, split CGST = floor(half), SGST = remainder. Rate comes from the invoice per item. |
| Total | Sum of line nets, rounded to the nearest rupee; difference shown as "Round off" |
| Batch choice | Earliest expiry first; spill into the next batch when one runs out; units already on this bill or on any other open bill count as used |
| Expiry | A batch marked 08/27 can be sold until 31 Aug 2027. Expired stock is never billed. |
| Register | H1 and X need patient name, doctor name and doctor address; X also needs patient address. H, H1, X are shown as Rx items. |
| Bill numbers | `26-27/000001`: financial year (April–March) and a sequence restarting each year. Given when a bill is saved, never to an open bill. Numbers are never reused; a cancelled bill keeps its number. |
| Stock | Kept in loose units (tablets), shown as packs where it divides evenly (`2x10`) |

### After a bill is saved

A Bills screen lists a day's bills with reprint and cancel. Cancel restores stock and
marks the bill cancelled. The H1/X register for a date range exports to CSV (for an
inspector or to print).

### Settings, printing, backups

- Shop profile: name, address, phone, GSTIN, drug licence numbers, receipt printer,
  receipt width (58 mm = 32 characters, 80 mm = 48), label printer (left empty by
  shops that don't use stickers), and how long an untouched open bill is kept
  (default 60 minutes; 0 = until saved or discarded).
- Receipts go to an ESC/POS thermal printer as raw text ("Rs." not "₹": most
  thermal printers can't print ₹). Stickers are 50 × 25 mm labels with a Code 128
  barcode, product name, batch, expiry and MRP.
- All data is one SQLite file in the shop PC's app-data folder. A copy is saved to
  a backups folder at start and exit, one per day, last 30 kept.

### Tech (my calls)

- Java 21, Maven, two modules: `core` (rules, storage, printing — no UI) and
  `desktop` (JavaFX 21 screens). The repository was already set up for Java.
- SQLite for the local file; JUnit, AssertJ and TestFX for tests; ZXing for
  barcodes; Commons CSV for invoices.
- IDs are UUIDs and bills store a copy of what was sold, so part 2 can sync rows
  without renumbering.
- Windows is the target shop PC; CI builds a Windows app folder with `jpackage`.

## Approaches considered

| Approach | Trade-off | Verdict |
|---|---|---|
| **Desktop app with a local database** (chosen) | Works offline by nature, talks to printers and scanners directly; needs an install on each PC | Fits "offline first" and devices best |
| Local web server + browser screen | Phones on the Wi-Fi could open the same screen; but browsers won't use the camera over plain Wi-Fi addresses and printing is clumsier | Revisit for part 3's phone link |
| Cloud web app with offline cache | One codebase everywhere; offline becomes the hard part, against the main requirement | Rejected |

## Parts 2 and 3 (outline only; each gets its own design)

- **Sync:** the counter stays the authority for stock and bills (append-only, pushed
  when online). Item and price edits made remotely flow down; latest edit wins.
  Sticker codes will need a per-counter prefix once there are several counters.
- **Cameras and phone:** start with a short trial to measure how well photos of
  strips can be read. A recognised medicine is only ever a suggestion the
  pharmacist confirms, because a wrong match is a patient-safety problem. Loose
  tablets are the least reliable case.

## Left to the builder

Screen layout details beyond the sketch, fonts, colours, label typography,
and log format.
