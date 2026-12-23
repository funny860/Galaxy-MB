# MedBilling

Billing for Indian medical stores, made for the counter. The pharmacist scans a pack, or types a few letters of
a medicine's name and picks it. They don't type out every line by hand. The app works with no internet: bills,
stock and customers live on the counter PC.

What it does:

- **Billing.** Phone number first, and a returning customer's name fills itself in. Then medicines by barcode,
  shop sticker or name (typos still match), with quantity in packs or loose tablets. Each line has its own
  discount, or the medicine's default discount is applied for you. Several bills can stay open at once, one per
  customer waiting at the counter. Bills left open and unsaved are removed after an hour; you can change that time
  in Settings. Schedule H1 and X medicines ask for the prescription details the register needs.
- **Receipts and stickers.** Prints to a thermal receipt printer (32 or 48 characters wide). Packs that have no
  usable barcode can get a printed sticker at stock-in, if the shop prints stickers.
- **Stock in.** Load the distributor's invoice file (CSV or Excel), check the rows, and import. Stock, batches,
  expiry dates and MRP are updated in one step.
- **Bills.** Look up any day's bills, reprint or cancel one, and export the Schedule H1 and X register.
- **More than one counter.** Other PCs in the shop can join the main counter and bill from the same stock.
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

## Keys

Everything a key does can also be done with the mouse or on a touch screen.

| Key | What it does |
|---|---|
| F1 | Billing |
| F5 | Stock in |
| F6 | Bills |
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
