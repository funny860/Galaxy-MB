# MedBilling

Billing for Indian medical stores, made for the counter. The pharmacist scans a pack, or types a few letters of
a medicine's name and picks it. They don't type out every line by hand. The app works with no internet: bills,
stock and customers live on the counter PC.

What it does:

- **Billing.** Phone number first, and a returning customer's name fills itself in. Then medicines by barcode,
  shop sticker or name (typos still match), with quantity in packs or loose tablets. Each line has its own
  discount, or the medicine's default discount is applied for you. Several bills can stay open at once, one per
  customer waiting at the counter. Bills left open and unsaved are removed after an hour; you can change that time
  in Settings. Schedule H1 and X medicines ask for the prescription details the register needs. Choose Cash, UPI
  or Card before saving; the receipt says how it was paid.
- **Camera.** A webcam reads barcodes and QR codes like a scanner, each pack once while it is in view. It can
  also suggest which medicine a pack is from photos the shop has taught it, for packs whose code won't read. A
  phone on the shop's Wi-Fi can be the camera too, with nothing to install on it.
- **Receipts and stickers.** Prints to a thermal receipt printer (32 or 48 characters wide). Packs that have no
  usable barcode can get a printed sticker at stock-in, if the shop prints stickers.
- **Stock in.** Load the distributor's invoice file (CSV or Excel), or type a paper bill in, check the rows, and
  import. Stock, batches, expiry dates and MRP are updated in one step.
- **Items.** Correct an item's details, see its batches and barcodes, and correct a batch's stock after a count
  or a breakage, with the reason and who made it kept.
- **Bills.** Look up any day's bills, reprint or cancel one, and export the Schedule H1 and X register. Day end
  totals the day by payment, counter, staff and GST slab, to print or save as a spreadsheet file.
- **Logins.** Optional: once the shop adds an owner, everyone signs in with a 4-digit PIN, and each bill records
  who made it.
- **More than one counter.** Other PCs in the shop can join the main counter and bill from the same stock.
- **Sync from anywhere (first version).** A shop hub on a server keeps a copy of the shop, and a laptop away from
  the shop can join it and see and change bills, items, customers and staff.
- **Windows and Mac.** An installer for Windows, and an app for Apple Silicon Macs.
- **Backups.** A copy of the data is made when the app starts and when it closes, one file per day. The last
  30 days are kept.

## Run it

**On Windows:** each build on GitHub (the repository's Actions tab, then the latest run, then Artifacts) makes
two downloads. Java comes inside both, so nothing else needs installing.

- `MedBilling-windows-installer`: unzip it and run the `.msi`. It adds MedBilling to the Start menu and the
  desktop, and to Windows' list of installed apps for removing it. Installing a newer build replaces the old
  one; the shop's data in `%APPDATA%\MedBilling` is kept.
- `MedBilling-windows`: the same app as a folder, for trying it without installing. Unzip it anywhere and run
  `MedBilling\MedBilling.exe`.

Windows may say "Windows protected your PC" the first time, because the app is not signed yet: choose
**More info**, then **Run anyway**.

**On a Mac** (Apple Silicon Macs only: M1 or newer): download `MedBilling-mac` from the same place. Java comes
inside it too.

1. Unzip it and open the `.dmg`.
2. Drag MedBilling into Applications.
3. The app is not signed yet, so the first time, Control-click MedBilling in Applications and choose **Open**,
   then **Open** again. If the Mac still won't open it, open **System Settings**, then **Privacy & Security**,
   and choose **Open Anyway** next to MedBilling.
4. The first time you tap the camera button, the Mac asks to let MedBilling use the camera: choose **Allow**.
   If the camera doesn't start then, tap the camera button again.

Installing a newer build: drag it into Applications again and choose **Replace**. The shop's data in
`~/Library/Application Support/MedBilling` is kept.

The app opens once per PC. Opening it again says "MedBilling is already open on this PC.", because two copies
would hand out the same bill numbers.

**From the source** (Java 21 and Maven 3.9 or newer):

```bash
mvn -DskipTests package
```

```bash
java -jar desktop/target/dist/medbilling.jar
```

## Test it

```bash
mvn verify
```

The screen tests open real windows. On a Linux machine with no display, run them on a virtual one:

```bash
xvfb-run -a mvn verify
```

To save a picture of every screen into a folder (Billing, Billing in large text, search, Stock in, Bills,
Settings, Counters):

```bash
xvfb-run -a -s "-screen 0 1600x1200x24" mvn -pl desktop -am verify -Dtest=ScreenshotsTest -Dsurefire.failIfNoSpecifiedTests=false -Dscreenshots=$PWD/screenshots
```

## Where the data lives

- On Windows: `%APPDATA%\MedBilling`
- On a Mac: `~/Library/Application Support/MedBilling` (in Finder: **Go**, then **Go to Folder**, and type it)
- Elsewhere: `~/.medbilling`
- Anywhere you choose: start Java with `-Dmedbilling.home=<folder>`

That folder holds `medbilling.db`, which has all bills, stock and settings. Its `backups` folder holds one copy
per day, named like `medbilling-2026-12-17.db`.

To go back to a backup on a shop with **one counter**, close the app and copy the backup over `medbilling.db`.

On a shop with **more than one counter**, don't copy a backup in by hand. An older copy would hand out bill
numbers that were already used, and the counters would stop syncing.

- A joined counter that lost its data starts again from a fresh install and joins the main counter again. The
  bills it had already sent are safe on the main counter.
- If the main counter loses its data, leave the other counters and the backups as they are, and get help before
  restoring anything. The app has no safe way yet to bring a main counter back from a backup.

## Invoice files for stock in

Stock in reads `.csv`, `.xlsx` and `.xls` files, as most distributor software exports them. The header row can
be anywhere in the first 30 rows. Column names are matched without regard to case, spaces or symbols, so
`Batch No.`, `BATCH NO` and `batchno` are the same.

| Column | Names it is known by | Needed |
|---|---|---|
| Item | Item Name, Item, Product, Product Name, Description, Item Description, Particulars | yes |
| Batch | Batch, Batch No, Batch Number, B.No | yes |
| Expiry | Exp, Expiry, Exp Date, Expiry Date | yes |
| Quantity | Qty, Quantity, Billed Qty | yes |
| MRP | MRP | yes |
| GST | GST, GST %, GST Rate, Tax, Tax %, IGST, IGST % (or both CGST and SGST below) | yes |
| CGST | CGST, CGST % | with SGST |
| SGST | SGST, SGST % | with CGST |
| Manufacturer | Mfr, Mfg, Mfgr, Company, Manufacturer | no |
| Pack | Pack, Packing, Pack Size, Pkg | no |
| Free | Free, Free Qty, F.Qty, Sch, Scheme | no |
| Rate | Rate, PTR, Purchase Rate, P.Rate | no |
| HSN | HSN, HSN Code, HSN/SAC | no |

Expiry can be written `08/27`, `8/27`, `08-2027`, `AUG-27`, `Aug 2027`, `2027-08` or `31/08/2027`. Rows that
can't be read are listed with their row number and the reason. Fix them in the file and load it again; nothing
is imported until every row reads.

## More than one counter

1. On the PC that keeps the shop's stock, open **Settings**, then tick **Let other counters join** under
   Counters. A shop key appears, like `WM3U-AWY7-9AQM-LRDY`.
2. On each other PC, open **Settings**, then choose **Join a main counter**. The main counter is found on the
   shop's network by itself; if it isn't, type its address (for example `192.168.1.10`). Type the shop key, give
   the counter a name, and choose **Join**.
3. When Windows asks whether to allow MedBilling on the network, allow it on **Private networks**. The counters
   talk over TCP port 47800, and find each other over UDP port 47801.

Every counter must run the same version of MedBilling. A counter on another version is refused with
"Counter software versions differ. Update every counter to the same MedBilling version." Update the main
counter and the others together.

Each counter keeps billing when the network is down, and catches up when it is back. Bill numbers carry the
counter, like `26-27/C2-000001`, so they never clash. Stock in, the shop's details and the open-bill time are set
on the main counter.

## Shop hub (sync from anywhere)

The shop hub is a copy of the shop on a server on the internet, like a counter that never sells. The main counter
keeps it up to date with every counter's changes, and a laptop away from the shop joins the hub the way a counter
joins the main counter. On the laptop, bills, day end, items, stock corrections, customers and staff then work as on
any other counter, and changes travel both ways through the hub.

**Run the hub on a server.** Any rented Linux server with Java 21 will do. Open TCP port 47800 to the internet in the
server's firewall. Start the hub with the shop key shown on the main counter, under **Settings**, **Counters**:

```bash
MEDBILLING_SHOP_KEY=ABCD-EFGH-JKLM-NPQR java -jar medbilling.jar --hub --port 47800 --data /var/lib/medbilling
```

Or with Docker, from this folder:

```bash
docker build -t medbilling-hub .
docker run -d --name medbilling-hub --restart unless-stopped -p 47800:47800 -v medbilling-hub:/var/lib/medbilling -e MEDBILLING_SHOP_KEY=ABCD-EFGH-JKLM-NPQR medbilling-hub
```

The hub keeps the key in its data folder, so it is needed again only when the main counter makes a new one. The hub
keeps a copy of its data each day in its `backups` folder, for 30 days.

**Connect the main counter.** On the main counter, open **Settings**. Under **Counters**, with **Let other counters
join** ticked, type the hub's address (for example `hub.example.com`; add `:port` if it isn't 47800) and tick **Sync
with the shop hub**. The first time, the main counter sends the hub a copy of the shop. From then on it swaps changes
with the hub every few seconds, and says there whether it is in sync. Billing never waits for the hub: when the
internet is down, changes wait on the main counter and go when it is back.

**Join from a laptop.** Install MedBilling on the laptop, open **Settings**, choose **Join a main counter**, type the
hub's address and the shop key, name the laptop and choose **Join**. Laptops get counter numbers from 10 up, so their
bills are numbered like `26-27/C10-000001`.

**Keep it safe.** The shop key is the only secret. Everything the counters, the hub and laptops send each other is
sealed with it, and anything sealed with another key is refused. The hub holds the key and a full copy of the shop's
data on its disk, as a counter does, so whoever controls the server can read the shop's data: rent it from someone you
trust and keep its logins to yourself. If the key gets out, choose **Change key** on the main counter, start the hub
again with the new key, and type it on each counter and laptop.

Not done yet:

- Stock in and the shop's details are still set on the main counter only, as on any joined counter.
- The main counter lists only the counters in the shop, not the laptops that joined through the hub.
- A laptop whose hub is out of reach says "Main counter not reachable".
- If the hub loses its data, the main counter fills it again by itself, but each laptop must join again from a fresh
  install, and changes it had not sent are lost.
- A counter that joined the main counter can't move to the hub; to use it away from the shop, join the hub from a
  fresh install.
- A shop whose data is over 512 MB, or takes more than 20 minutes to upload, can't fill a hub yet. The server needs
  about three times the size of the shop's data in memory while it is filled.
- The hub has been tried on one machine only, not yet on a real server on the internet.

## Camera

Plug in a webcam and tap the camera button at the left end of the scan box in Billing. Hold one pack at a time
inside the box on the picture, with its barcode towards the camera: the pack is added once, even if it stays in
view, and a second pack of the same medicine is added when it is shown again. All the codes read on a pack add it
once. A QR code that only holds a web link is never used or linked. To use another camera, or none, open
**Settings** and choose under **Camera**.

For a pack whose code won't read, hold it inside the box and tap **What is this?**. The app suggests up to three
medicines from photos of packs the shop has taught it, and adds nothing until you tap one. To teach it a pack,
tap **Teach this pack**, search for the medicine, tap it, and save the photo. Photos taught on one counter reach
every counter. Suggestions get better with a few photos of each pack, taken the way packs are held at the counter.

The camera can't tell loose tablets apart.

### Using a phone

A phone on the shop Wi-Fi can be the camera, with nothing to install. In Billing, tap the phone button beside the
scan box, then scan the code shown with the phone's camera and open the page. Tap **Take a photo of the pack**:
each photo adds one pack, and the phone shows what was added. If no code is read, the counter shows what the pack
looks like and adds nothing until you tap one. Tap **Stop using the phone** when done; the address then stops
working, and a new one is made next time. Each counter can have its own phone. The first time, Windows may ask
whether to allow MedBilling on the network: choose **Allow** for private networks.

## Items and stock corrections

**Items** (F7) lists every medicine, or only those whose stock has gone below zero, or expired batches still in
stock. Pick one to change its generic name, manufacturer, HSN, GST, schedule or default discount. Its name and
pack size come from invoices and stay as they are. Its barcodes are listed there too; **Unlink** one that was
linked to the wrong medicine.

To correct a batch's stock, choose the batch, then **Correct stock**. Type either the count found on the shelf
(**New count**) or how many to remove (**Take off**), in packs or loose units as in billing (`2` or `15t`), and
choose a reason. Each correction is kept under **History of this batch**, and reaches every
counter. Each line there says who made the correction, or **Not signed in** if nobody was signed in then.

## Typing a paper bill in

When a distributor gives only a paper bill, choose **Type the bill** on Stock in. Type each row as it is on the
invoice and choose **Add row**. The rows are checked as an invoice file is, then imported the same way.

## Day end

On **Bills**, switch to **Day end** to see a day's takings by payment (Cash, UPI, Card), by counter, by staff
and by GST slab, with discounts given. A bill cancelled on the day it was made is listed but left out of the
totals. A bill from an earlier day that is cancelled today stays in its own day's totals and is listed today under
**Refunds for earlier bills**; **Net collected** is today's takings less those refunds, by payment mode too.
**Print day end** prints it on the receipt printer; **Save as CSV** saves a file that opens in Excel.

Bills saved before payment modes existed count as Cash.

## Logins

Logins are off until the shop adds an owner. In **Settings**, under **Staff**, add the owner first with a name,
**Owner** as the role and a 4-digit PIN, then add the others as **Staff**. From then on each counter starts on
"Who is at the counter?": tap your name and type your PIN. **Lock** on the left side signs you out.

Staff can bill, stock in and see bills, including Day end. Only owners can open Settings and Items, and cancel
bills. Staff are shared by every counter. When an owner is added on one counter, the others that are running
lock within a few seconds, but a counter in the middle of a bill waits until that bill is saved or discarded.

If every owner has forgotten their PIN, start MedBilling once with `--reset-staff` (for example
`MedBilling.exe --reset-staff` from a command prompt in its folder). This removes all staff on every counter, so
logins are off again; add the owner again in Settings.

## Keys

Everything a key does can also be done with the mouse or on a touch screen.

| Key | What it does |
|---|---|
| F1 | Billing |
| F5 | Stock in |
| F6 | Bills |
| F7 | Items |
| F9 | Settings |
| F2 | New bill |
| F4 | Change the quantity of the selected line |
| F8 | Change the discount of the selected line |
| Ctrl+F8 | Discount on the whole bill |
| F10 | Save and print the bill |
| Del | Remove the selected line |
| Esc | Clear the search; on an empty search, offer to discard the bill |
| Ctrl+1 … Ctrl+9 | Go to open bill 1 to 9 |
| Ctrl+Tab | Go to the next open bill |

## Fonts

The app uses Atkinson Hyperlegible Next and Atkinson Hyperlegible Mono, from the Braille Institute, under the SIL
Open Font License 1.1. The font files and their licence texts (`OFL-Next.txt`, `OFL-Mono.txt`) are in
`desktop/src/main/resources/fonts`.
