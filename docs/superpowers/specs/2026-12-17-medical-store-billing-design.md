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
- **More than one counter** in the same shop, billing at the same time.
- **Excel invoice files** at stock-in, not only CSV.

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
- Stock arrives from the distributor's invoice file (CSV or Excel), not by typing.
- A shop can run several counters (up to 9) billing at once from the same stock,
  and each one keeps billing if the shop's network or the main PC goes down.
- Shops that want them can print stickers at stock-in for packs without a usable
  code. This is the shop's choice: it is off unless a label printer is set.
- Schedule H1/X register is kept automatically.
- Works with no internet, ever. Nothing in part 1 goes to the internet; counters
  talk only to each other, over the shop's own network.
- Looks and feels like a well-made modern app. Every action has a visible button
  that works with a mouse or a touch screen; keys are shortcuts, never the only way.

### Non-goals (for part 1)

Sync to the cloud, cameras, phones (parts 2–3). Customer returns of part of a
bill, purchase returns to distributors, accounting/ledgers, credit customers,
reading handwritten prescriptions, and moving the main-counter role to another PC
(done by hand for now, if the main PC is replaced).

Worth adding next, because the bill now starts from the phone: **repeat a
customer's last bill** for regular (chronic) medicines, with one key press.

### Anti-goals (it fails if…)

- a printer problem stops a bill from being saved;
- a network problem between counters stops any counter from billing;
- expired stock can be billed;
- an H1/X drug can be billed without the register details;
- a bill's money doesn't add up exactly (amounts are whole paise, never floating point).

### The billing screen

Mockup: https://claude.ai/artifact/BNT3QTFn7Y4Nje8dqAGZD5 (billing screen, and
the list that appears while typing a name).

```
 Billing  │ [1 Ravi Kumar ₹273.00 ×] [2 Walk-in ₹54.00 ×] [+ New bill F2]
   F1     │
 Stock in │ [▥ Scan a pack or type a medicine name        ] [− 1 +] [Add] │ Phone [98480 12345]
   F5     │                                                             │ Name  [Ravi Kumar ]
 Bills    │ Bill for Ravi Kumar          [% Discount on all] [Discard]  │ Returning customer
   F6     │ Item             Batch   Qty       MRP   Disc  Amount       │──────────────────────
 Settings │ DOLO 650 TAB     DL4471  [− 2 +]  30.20  (10%)  54.36  [bin]│ Prescription (H1)
   F9     │ CEFIX 200 Rx H1  CF0923  [− 1 +] 109.00  ( 0%) 109.00  [bin]│ Patient  Doctor
          │ COFREX SYRUP     SY1182  [− 1 +] 115.00  ( 5%) 109.25  [bin]│ Doctor address
          │ ┄┄┄┄ Scan the next pack, or type its name above ┄┄┄┄┄┄┄┄┄┄  │──────────────────────
          │                                                             │ Items, Discount, GST
          │                                                             │ To collect  ₹273.00
Backed up │ Keys for the selected line: F4 qty  F8 discount  Del  Esc   │ [Save and print  F10]
 9:12 am  │                                                             │ [Save without printing]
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

The same three steps work with the mouse: click a suggestion to add one pack, or
set the packs with the − and + buttons next to the field and press Add.

Scanning the same batch again adds another pack to its line. Every line has its own
controls: − and + change it by one pack, the box takes a typed quantity, the
discount button opens a small editor with 0%, 5%, 10%, 15% and 20% to tap or any
other number to type, and the bin button removes the line. "Discount on all" does
the same for every line. Each line's discount starts at the item's default
discount. Keys do the same on the selected line: F4 quantity, F8 discount, Ctrl+F8
every line's discount, Del remove.

When the bill has H1 or X items, a Prescription panel appears on the right with
patient name (filled from the customer), doctor name and doctor address, plus
patient address for X. "Save and print" (F10) saves and prints; if a needed detail
is missing it doesn't save, and instead highlights that field and says what is
missing. "Save without printing" saves only.

**Several customers at once.** A bill stays open (a draft) until it is saved or
discarded, so the pharmacist can start a bill for the next customer while the first
one waits.

- **Starting and switching:** "New bill" (F2) starts another bill. Each open bill
  is a tab along the top showing its number, customer and amount; clicking it (or
  Ctrl+Tab, Ctrl+1…9) switches to it. Each keeps its own customer, items,
  discounts and prescription details.
- **Shared stock:** a strip on one open bill counts as taken for the others, so two
  bills never promise the same stock. The message says so: "Out of stock (5 on
  other open bills)". The stock itself only goes down when a bill is saved.
- **Saving and discarding:** saving a bill closes it and shows the next open one.
  The × on a bill's tab, the "Discard bill" button, or Esc on an empty scan field
  asks "Discard this bill?". An empty bill closes without asking.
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

The distributor's file is dropped onto the screen (or picked with "Choose file"),
with the distributor name, invoice number and date. CSV and Excel (.xlsx, and the
older .xls) are both read. In an Excel file the first sheet that has a header row
is used, so a summary sheet in front is fine; dates typed as real Excel dates,
percentages formatted as %, and numbers worked out by formulas are all read as
the shop sees them on screen. A password-protected Excel file is refused with a
message to save a copy without the password.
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
| Bill numbers | `26-27/000001`: financial year (April–March) and a sequence restarting each year. Given when a bill is saved, never to an open bill. Numbers are never reused; a cancelled bill keeps its number. Each extra counter has its own series: counter 2 writes `26-27/C2-000001` (GST allows a separate series per counter). |
| Stock | Kept in loose units (tablets), shown as packs where it divides evenly (`2x10`). A counter never sells more than it knows is in stock, but two counters cut off from each other can both sell the last strip; both bills stand, and stock shows below zero until the next stock-in. |

### After a bill is saved

A Bills screen lists a day's bills; clicking one shows the bill as the customer's
receipt, with Reprint and Cancel buttons. Cancel restores stock and marks the bill
cancelled. The H1/X register for a date range exports to CSV (for an
inspector or to print).

### Settings, printing, backups

- Shop-wide (set on the main counter, copied to the others): name, address,
  phone, GSTIN, drug licence numbers, and how long an untouched open bill is kept
  (default 60 minutes; 0 = until saved or discarded).
- Per counter: receipt printer, receipt width (58 mm = 32 characters, 80 mm = 48),
  label printer (left empty by shops that don't use stickers), and text size
  (Normal or Large, for a screen across the counter or older eyes).
- Receipts go to an ESC/POS thermal printer as raw text ("Rs." not "₹": most
  thermal printers can't print ₹). Stickers are 50 × 25 mm labels with a Code 128
  barcode, product name, batch, expiry and MRP.
- All data is one SQLite file in the shop PC's app-data folder. A copy is saved to
  a backups folder at start and exit, one per day, last 30 kept. Every counter
  backs up its own copy.

### More than one counter

A shop with two or three billing PCs runs one copy of the app on each.

- **Main counter:** one PC is the main counter; a shop with one PC has only that.
  In Settings › Counters it turns on "Let other counters join", which shows a shop
  key of 16 letters and digits (like a Wi-Fi password).
- **Joining:** on a new PC, "Join a main counter" lists the main counters found on
  the shop's network (or takes the main PC's address typed in), asks for the shop
  key, copies the main counter's data, and makes the PC counter 2, 3, and so on.
  A PC that already has saved bills can't join, so no bills are ever overwritten.
- **Every counter keeps a full copy** of the shop's items, stock, customers and
  bills, and keeps billing from it when the network or the main PC is down. When
  they can reach each other again the counters catch up within seconds. Bills
  that haven't reached the main counter yet are counted on screen.
- **Who does what:** any counter bills, cancels bills, adds customers and links
  barcodes. Stock-in and shop details are done on the main counter only, so items
  and sticker codes never clash. Printers and text size are set on each counter.
- **Stock between counters:** a bill saved on any counter takes its stock off
  everywhere once it arrives. Open bills hold stock only on their own counter.
- **When two counters change the same thing** (a customer's name, a barcode link),
  the later change wins on every counter.
- **Privacy:** everything sent between counters is encrypted with the shop key, so
  a phone or PC on the shop Wi-Fi without the key can't read patient details or
  send fake bills.
- **Status:** the foot of each counter's rail shows which counter it is and whether
  it is in sync, e.g. "Counter 2 · In sync" or "Main counter not reachable since
  10:40 am. Billing continues. 3 bills to send."

### Look and feel

The screen is built for a shop counter: read at arm's length, used in a hurry,
sometimes with a touch screen.

- **Layout:** a left rail switches between Billing, Stock in, Bills and Settings,
  each button showing its key (F1, F5, F6, F9), with the time of the last backup at
  its foot. Everything on the billing screen is
  visible at once on a 1366 × 768 screen, the most common shop PC size, with no
  scrolling for a bill of up to six lines.
- **Type:** Atkinson Hyperlegible Next for words, Atkinson Hyperlegible Mono for
  amounts, batch numbers and codes so digits line up and 0/O and 1/l never look
  alike. Both fonts ship inside the app (they are open source), so nothing is
  downloaded. Mono has no ₹ sign, so ₹ is always drawn in Next. Item names 17 px,
  the amount to collect 40 px.
- **Colour:** a pale grey-green background (#E8EDEB) with white sheets, dark green
  ink (#1D2B27), chemist green for the main action and selection (#0B7A4B), red only
  for Rx tags, removals and errors (#B3261E), amber for stock expiring within 3
  months (#8A5A00 on #FFF3D6). Every text colour passes 4.5:1 contrast.
- **Sizes:** buttons and fields are at least 44 px tall so a finger can hit them.
  Keyboard focus always shows as a green outline.
- **Icons:** Feather line icons (open source, shipped with the app) next to words,
  never instead of them, except the bin and × which also have tooltips.
- **Messages:** one message line under the scan field, green for done ("Saved bill
  26-27/000123"), red for problems ("Out of stock (5 on other open bills)"). It
  stays until the next action. Empty screens say what to do next ("Scan the next
  pack, or type its name above").
- **Text size:** Large scales every size by 1.25.

### Tech (my calls)

- Java 21, Maven, two modules: `core` (rules, storage, printing — no UI) and
  `desktop` (JavaFX 21 screens). The repository was already set up for Java.
- SQLite for the local file; JUnit, AssertJ and TestFX for tests; ZXing for
  barcodes; Commons CSV and Apache POI for invoices.
- IDs are UUIDs and bills store a copy of what was sold, so counters (and later
  the cloud, in part 2) can share rows without renumbering.
- Counters share a change log: every saved bill, cancellation, stock-in, item,
  customer, barcode link and shop setting is also written as a change, and the
  counters swap changes with the main counter every few seconds over HTTP on port
  47800, each message sealed with AES-GCM using a key made from the shop key.
  Counters find the main counter with a broadcast on UDP port 47801. All of this is
  in the JDK; Gson writes the changes as JSON.
- Windows is the target shop PC; CI builds a Windows app folder with `jpackage`.

## Approaches considered

| Approach | Trade-off | Verdict |
|---|---|---|
| **Desktop app with a local database** (chosen) | Works offline by nature, talks to printers and scanners directly; needs an install on each PC | Fits "offline first" and devices best |
| Local web server + browser screen | Phones on the Wi-Fi could open the same screen; but browsers won't use the camera over plain Wi-Fi addresses and printing is clumsier | Revisit for part 3's phone link |
| Cloud web app with offline cache | One codebase everywhere; offline becomes the hard part, against the main requirement | Rejected |

For more than one counter:

| Approach | Trade-off | Verdict |
|---|---|---|
| **Every counter keeps a full copy and swaps changes through the main counter** (chosen) | Billing never waits on the network; the cost is a change log, and the rare case of two cut-off counters selling the same last strip | Fits "offline first" |
| Only the main counter holds data; the others are screens over the network | One stock figure, simpler; but when the main PC or the Wi-Fi is down, every other counter stops billing | Rejected: against the main requirement |
| One database file in a shared Windows folder | No sync code; but SQLite over Windows file sharing can corrupt the file | Rejected |

## Parts 2 and 3 (outline only; each gets its own design)

- **Sync:** the main counter pushes the same change log the counters already swap
  to a cloud service when online, and takes in item and price edits made remotely;
  latest edit wins.
- **Cameras and phone:** start with a short trial to measure how well photos of
  strips can be read. A recognised medicine is only ever a suggestion the
  pharmacist confirms, because a wrong match is a patient-safety problem. Loose
  tablets are the least reliable case.

## Left to the builder

Spacing details beyond the mockup, label typography, and log format.
