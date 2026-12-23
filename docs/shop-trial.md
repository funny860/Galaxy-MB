# Shop trial checklist

Try MedBilling on the shop's own counter PC, with the shop's own scanner, printer and camera, before relying on
it. The shop owner and the person helping them work through it together over one or two days. Do each test,
tick the box if it went as it should, and write what really happened on the line below it, even when it worked.

Trial bills are real bills in the app's records. Cancel them at the end, signed in as the owner. If you want to
start with no trial data before going live, ask us first.

Day 1: sections 1 to 3 and tests 1 to 13. Day 2: tests 14 to 20, then section 5.

## 1. What to have ready

- [ ] The counter PC with Windows 10 or 11 (this becomes the main counter)
- [ ] A second PC for a second counter, on the same shop network (cable or Wi-Fi)
- [ ] A USB barcode scanner
- [ ] A webcam, or a laptop with a camera
- [ ] A receipt printer, 58 mm or 80 mm, installed in Windows, that prints a Windows test page
- [ ] A label printer for stickers, only if the shop uses one
- [ ] A phone on the shop Wi-Fi
- [ ] 2 or 3 real distributor invoices as Excel or CSV files on a pen drive, and one paper invoice
- [ ] 20 real packs from the shelf: most with barcodes, some with QR codes, 3 or 4 whose code won't scan, at
  least one Schedule H and one Schedule H1 item, and one strip you sell loose
- [ ] This checklist, a pen, and a phone to photograph the screen

## 2. Install

**Windows.** From the latest build (the repository's Actions tab, then the latest run, then Artifacts),
download `MedBilling-windows-installer`. Unzip it and run the `.msi`. If Windows says "Windows protected your
PC", choose **More info**, then **Run anyway**.

Should: MedBilling is in the Start menu and on the desktop, and opens on Billing.

- [ ] Worked. What happened: ______________________________________________

Open MedBilling a second time while it is open.

Should: it says "MedBilling is already open on this PC." and nothing else opens.

- [ ] Worked. What happened: ______________________________________________

**If you use a Mac:** install the Mac version as its instructions say, then do every test below on the Mac too.
Write down anything that looks or works differently from Windows.

- [ ] Installed and opens. What happened: _________________________________

## 3. Set up the shop

Open **Settings** (F9). Fill in the shop name, address, GSTIN, drug licence numbers and phone. Under
**Printers**, choose the receipt printer and set **Receipt width**: 32 for a 58 mm printer, 48 for 80 mm.
Choose the label printer only if you print stickers. Under **Camera**, choose the webcam. Choose **Save
settings**.

Should: "Settings saved". Closing and opening the app keeps everything.

- [ ] Worked. What happened: ______________________________________________

## 4. Tests

Do each test once with the keys (F2, F4, F8, F10) and once with the mouse or touch screen.

**1. Billing by scanner.** New bill (F2). Type a customer's phone number and name. Scan 5 different packs.
Scan one of them again. Then scan a pack the app has never seen.
Should: each scan adds the right medicine at once, with its batch and MRP, and the scan box is ready for the
next scan. Scanning the same pack again adds one more. The unknown pack asks which medicine it is; after you
pick it once, the next scan adds it straight away.

- [ ] Worked. What happened: ______________________________________________

**2. Billing by typing.** On a new bill, type the phone number from test 1. Then type 3 or 4 letters of a
medicine's name, with one letter wrong, and pick it. Select the loose strip's line, press F4 and type `5t`.
Should: the customer's name fills itself in. The right medicine is in the list despite the wrong letter. Five
loose tablets cost the pack MRP divided by the pack size, times 5.

- [ ] Worked. What happened: ______________________________________________

**3. Schedule H and H1.** Bill the Schedule H1 item, then the Schedule H item.
Should: the H1 item asks for the doctor and patient details, and the bill won't save until they are filled.
The H item bills like any other. On **Bills** (F6), **Export register** saves a file that lists the H1 bill.

- [ ] Worked. What happened: ______________________________________________

**4. Open bills and when they are removed.** Start a bill with 2 items. Press F2 and start a second one. Move
between them with Ctrl+1 and Ctrl+2. Then in Settings set **Remove unsaved open bills after** to 2 minutes,
save, and leave one bill untouched for 3 minutes.
Should: each bill keeps its own items. After about 3 minutes, "Removed 1 open bill untouched for 2 minutes"
and that bill is gone. Set the time back to 60 afterwards.

- [ ] Worked. What happened: ______________________________________________

**5. Discounts.** On a line, press F8 and give 10%. Press Ctrl+F8 and give a discount on the whole bill. In
**Items** (F7), give one medicine a default discount, then bill it.
Should: the totals match a calculator. The medicine with a default discount gets it without asking.

- [ ] Worked. What happened: ______________________________________________

**6. Payment modes.** Make three bills: one paid by Cash, one by UPI, one by Card. Save each with F10.
Should: each receipt says how it was paid, for example "Paid by UPI".

- [ ] Worked. What happened: ______________________________________________

**7. Printing.** Look closely at the receipts from test 6. Reprint one from **Bills**. Then switch the printer
off and save a bill.
Should: nothing is cut off at the right edge, the shop's details are at the top, and the amounts line up.
With the printer off, the bill is still saved and can be reprinted once the printer is back on. Write
down what the app said.

- [ ] Worked. What happened: ______________________________________________

**8. Stock in from a file.** Open **Stock in** (F5) and load a real invoice file. Check the rows and choose
**Import**. If you print stickers, print one for a pack with no usable barcode and scan the sticker in Billing.
Should: every row reads, or the rows that don't are listed with their row number and the reason. After
importing, the stock, batches, expiry dates and MRP are right in **Items**. The sticker scans.

- [ ] Worked. What happened: ______________________________________________

**9. Stock in typed by hand.** Choose **Type the bill** and type 3 rows from the paper invoice, choosing
**Add row** after each. Import.
Should: the rows are checked like a file's, and the stock is right afterwards.

- [ ] Worked. What happened: ______________________________________________

**10. Item edits.** In **Items**, pick a medicine and change its schedule, GST and default discount. Unlink a
barcode. Try the filters for stock below zero and expired batches.
Should: the next bill uses the new details. The unlinked barcode asks which medicine it is the next time it is
scanned.

- [ ] Worked. What happened: ______________________________________________

**11. Stock corrections.** Do this after test 13, signed in as the owner. Pick a batch, choose **Correct
stock**, type the **New count** you find on the shelf, and choose **Count correction**. Then **Take off** 1
with the reason **Damaged** and a note.
Should: the stock changes each time. **History of this batch** lists both corrections with the date, reason,
note and who made them. The same history shows on the second counter.

- [ ] Worked. What happened: ______________________________________________

**12. Two counters.** On the main counter, open **Settings**, then tick **Let other counters join** and note
the shop key. Install MedBilling on the second PC, open **Settings**, choose **Join a main counter**, type the
key, name the counter and choose **Join**. If Windows asks, allow MedBilling on **Private networks**. Make a
bill on the second counter.
Should: the second counter finds the main counter by itself (if not, type its address). Its bill numbers
carry the counter, like `26-27/C2-000001`. Within a few seconds the bill shows on the main counter and the
stock goes down there too.

- [ ] Worked. What happened: ______________________________________________

Now pull the second counter's network cable (or switch off its Wi-Fi) for 5 minutes. During that time make 2
bills on each counter, selling the same medicine on both. Plug it back in.
Should: both counters keep billing while apart. Soon after plugging back, all 4 bills show on both counters,
no bill number is used twice, and the stock is the same on both and matches the shelf.

- [ ] Worked. What happened: ______________________________________________

**13. Logins and Lock.** In **Settings**, under **Staff**, add the owner with the role **Owner** and a 4-digit
PIN, then a staff member with the role **Staff**. Keep a bill half-done on the second counter while you do it.
Should: from then on each counter asks "Who is at the counter?" when it starts and after **Lock**. The
second counter locks within a few seconds, but
only after its half-done bill is saved or discarded. A wrong PIN says "Wrong PIN. Try again." Signed in as
staff, you can bill, stock in and see bills, but not open Settings or Items, or cancel a bill. **Lock** signs
you out. Each bill records who made it, and Day end shows the takings by staff.

- [ ] Worked. What happened: ______________________________________________

**14. Day end, with a refund for an earlier day's bill.** On day 2, signed in as the owner, open **Bills**,
pick a day-1 bill paid by UPI and choose **Cancel bill**. Also cancel a bill made today. Switch to **Day end**
for today, then for day 1. Choose **Print day end**, then **Save as CSV** and open the file in Excel.
Should: day 1's totals still include the day-1 bill. Today lists it under **Refunds for earlier bills**, and
**Net collected** is today's takings less that refund, for UPI too. Today's cancelled bill is listed but left
out of the totals. The totals by payment match the cash drawer and the UPI and card statements. The printout
has no figure cut off, and Excel shows ₹ and names correctly.

- [ ] Worked. What happened: ______________________________________________

**15. Webcam: barcodes and QR codes.** In Billing, tap the camera button at the left end of the scan box. Hold
one pack at a time inside the box on the picture. Keep one pack in view for 5 seconds, take it away and show
it again. Show a pack with a QR code. Show two different packs at once. Try in the shop's normal light.
Should: a pack is added once while it stays in view, and once more when shown again. QR codes read like
barcodes; a QR code that only holds a web link adds nothing. With two packs in view, only one is added and a
note says so.

- [ ] Worked. How far from the camera, and how quickly: ______________________

**16. Teaching packs and What is this?** For the 3 or 4 packs whose code won't scan, tap **Teach this pack**,
search for the medicine, tap it and **Save photo**. Take 3 photos of each, held the way you hold packs at the
counter. Then hold each one up and tap **What is this?**.
Should: up to three medicines are suggested, each marked as a strong, fair or weak match, and nothing is added
until you tap one. The right medicine is among them. The photos reach the second counter too. Loose tablets
are not recognised; don't rely on the camera for them.

- [ ] Worked. Right medicine first for how many packs: ____ of ____

**17. A phone as the camera.** If your version can use a phone as the camera, connect the phone on the shop
Wi-Fi as its instructions say, then repeat test 15 with the phone. If it can't yet, skip this test.
Should: the phone reads packs the same way the webcam does.

- [ ] Worked   [ ] Not in this version. What happened: __________________________

**18. Backups.** Close MedBilling and open it again. In File Explorer, type `%APPDATA%\MedBilling` in the
address bar and open the `backups` folder.
Should: there is a file for today, named like `medbilling-2026-12-23.db`. Don't try restoring a backup during
the trial.

- [ ] Worked. What happened: ______________________________________________

**19. Large text.** In **Settings**, under **Display**, tick **Large text** and save. Go through Billing, Stock
in, Bills, Items and Settings on the shop's own screen.
Should: everything is bigger and readable from across the counter. No word or number is cut off or overlaps
another.

- [ ] Worked. What happened: ______________________________________________

**20. A normal hour.** Bill real customers for an hour with the scanner and the printer.
Should: billing is at least as quick as the shop's way today.

- [ ] Worked. What slowed you down: _______________________________________

## 5. What to send us

- This checklist, with every "what happened" line filled in.
- For each problem, a photo of the whole screen, including any message the app showed.
- The printed day end from test 14 (a photo is fine) and the CSV file.
- A printed receipt, and the model of the PC, printer, scanner and webcam.
- The app's data, from each counter. Close MedBilling first, then copy the whole folder:
  - Windows: `%APPDATA%\MedBilling` (type it in the File Explorer address bar)
  - If you use a Mac: `~/.medbilling` (in Finder, choose **Go**, then **Go to Folder**), unless the Mac
    instructions name another folder
  - If MedBilling was started with `-Dmedbilling.home=<folder>`, that folder instead

  It holds `medbilling.db` (all bills, stock and settings) and the `backups` folder (one copy per day, like
  `medbilling-2026-12-23.db`). These files hold customers' names and phone numbers: send them to us directly,
  not on a group chat.
