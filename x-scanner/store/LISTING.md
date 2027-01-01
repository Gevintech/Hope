# Google Play listing: X Scanner

## App name (max 30)

X Scanner: PDF & Doc Scanner

## Short description (max 80)

Scan documents to PDF, sign, edit and extract text. No account needed.

## Full description (max 4000)

X Scanner turns your phone into a document scanner and PDF toolkit. Point it at a page, and get a clean PDF you can sign, edit, organize and share. There is no account to create, and your documents stay on your phone.

SCAN ANYTHING
• Documents: page edges are found for you and the page is straightened
• ID cards: front and back together on one page, at real size
• Full books in one go: photograph page after page, by hand or hands-free on a timer, and get left and right pages as separate pages of one PDF
• Passports, and any thick stack of paper
• Receipts and whiteboards, with colors tuned for each
• Scan to text: photograph a page and get its words
• ID photo sheets, ready for a 4 x 6 inch print

EDIT PDFS
• Add text and images to any page
• Mark up with a pen or highlighter
• Hide private details: covered content is removed from the saved copy
• Sign with your finger
• Drag pages into a new order, turn them or delete them
• Add page numbers and watermarks

PDF TOOLS
• Merge several PDFs into one, or split one into many
• Compress large scans before you email them
• Lock a PDF with a password, or remove a password you know
• Turn pictures into PDF, and PDF pages into pictures
• Extract text from scans and photos, then copy it or save it as a Word file

CLEAN UP SCANS
• Digital copy: printed words become sharp, real text on white paper, while photos and signatures stay in place
• Even out shadows and whiten the paper
• Remove blue, red and green pen from printed pages
• Clear pale marks from behind text

STAY ORGANIZED
• Colored folders, favorites, search and sorting
• Share, print or save a copy to your phone
• White theme by default, with dark mode when you want it
• Back up every file in one ZIP

PRIVATE BY DESIGN
Scanning, text recognition and editing all happen on your phone. Your documents are not uploaded to us. Lock the app with your phone's PIN, pattern or fingerprint, and block screenshots if you like.

PRO TOOLS, YOUR WAY
Single and multi-page scanning, ID cards, signing, merging, marking up, locking and sharing are free. Tools with a Pro badge include digital copy, full books, many pages, extract text, PDF to Word, PDF to image, split, compress, watermark, page numbers and scan clean-up. Open them all in one of two ways:
• Watch a short video ad to open every Pro tool for 30 minutes
• Subscribe to Premium for every tool and no ads

New subscribers can try the yearly plan free for 5 days. After the trial, the yearly price shown in the app is charged each year until you cancel. Cancel in Google Play before the trial ends and you pay nothing. A monthly plan is also available.

GOOD TO KNOW
The free version shows ads, sometimes full screen after you close a document. Text extraction reads languages written in the Latin alphabet, such as English, Spanish and French. Automatic edge detection uses Google Play services. Documents are stored only on your phone, so back up anything important before you uninstall the app.

## Release notes (max 500)

Scan documents, IDs, receipts and whole books to PDF, then sign, edit, merge, compress, lock and extract text, all on your phone. New: Digital copy turns a scan into sharp, real text and keeps its pictures. Premium opens every tool with no ads, or watch an ad to open Pro tools for 30 minutes.

## Store settings

| Field | Value |
| --- | --- |
| App or game | App |
| Category | Productivity |
| Tags | Choose from Google's list, for example Document scanner and PDF |
| Price | Free |
| Contact email | Yours. It is shown publicly |
| Privacy policy | https://github.com/Gevintech/Hope/blob/main/x-scanner/PRIVACY.md |

## Graphics

| File | Use |
| --- | --- |
| `icon-512.png` | App icon, 512 x 512 |
| `feature-graphic.png` | Feature graphic, 1024 x 500 |
| `screenshots/1.png` to `8.png` | Phone screenshots, 1080 x 1920, in this order |

## App content answers

**App access:** All functionality is available without special access.

**Ads:** Yes, the app contains ads.

**Advertising ID:** Yes. Purpose: Advertising or marketing.

**Content rating:** Category "All other app types". Answer No to violence, sexuality, language, controlled substances, gambling, user interaction and content sharing between users, and location sharing. In-app purchases of digital goods: Yes.

**Target audience:** 13 and over. Do not include children, because the app shows ads that are not child-directed.

**News app, health app, government app, financial features:** No to each.

**Data safety**

- Does the app collect or share user data? Yes
- Encrypted in transit? Yes
- Account creation? The app does not allow accounts

| Data type | Collected | Shared | Purpose |
| --- | --- | --- | --- |
| Approximate location (from IP address) | Yes | Yes | Advertising, analytics, fraud prevention |
| App interactions | Yes | Yes | Advertising, analytics, fraud prevention |
| Crash logs and diagnostics | Yes | Yes | Advertising, analytics, fraud prevention |
| Device or other IDs | Yes | Yes | Advertising, analytics, fraud prevention |
| Purchase history | No | No | Handled by Google Play |
| Photos, files and documents | No | No | Processed on the phone only |

These cover what Google documents for AdMob and ML Kit. Compare them with Google's current disclosure pages before you submit, because they are your declaration.

## Upload checklist

1. In AdMob, add your phone as a test device, and publish the European regulations message under Privacy & messaging.
2. Merge this branch so the privacy policy address works.
3. In Play Console, create the app and accept Play App Signing.
4. New personal developer accounts must run a closed test first: at least 12 testers for 14 days in a row. Organization accounts are exempt.
5. Upload the `.aab`, paste the text above and add the graphics.

## Premium subscription

The GitHub workflow creates all of this for you. These are the same steps by hand.

The app looks for exactly this product. Prices, currencies and the trial are read from Google Play, so you can change them later without a new version.

1. In Play Console, set up a payments profile if you don't have one.
2. Upload version 1.4.0 or later to any testing track first. Subscriptions can't be created before Google has seen a bundle with billing.
3. Go to Monetize with Play, Products, Subscriptions, and create a subscription with product ID `premium` and the name "Premium".
4. Add a base plan with ID `yearly`: auto-renewing, every year, 9.88 USD. Activate it.
5. Add a base plan with ID `monthly`: auto-renewing, every month, 1.80 USD. Activate it.
6. Add an offer with ID `trial` to the `yearly` plan: for new customers who never had this subscription, with one free trial phase of 5 days. Activate it.
7. Under Settings, License testing, add your own Gmail address so that you can subscribe without being charged.
