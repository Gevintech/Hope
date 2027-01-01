# X Scanner

PDF and document scanner for Android. No accounts: documents are stored and processed on the phone.
Kotlin, Jetpack Compose, Android 7.0 (API 24) and up.

## Build

    ./gradlew :app:assembleDebug        # app/build/outputs/apk/debug
    ./gradlew :app:assembleRelease      # smaller and faster
    ./gradlew :app:connectedAndroidTest # PDF, clean-up and OCR tests, needs a phone or emulator

Or open the `x-scanner` folder in Android Studio.

## Before you publish

1. **AdMob.** `gradle.properties` holds the live app ID and rewarded ad unit ID used by release builds.
   Debug builds always use Google's test ads. Before you watch ads in a release build yourself, add your
   phone as a test device in AdMob, because watching your own live ads can get the account suspended.
2. **Consent form.** In AdMob, under Privacy & messaging, publish the European regulations message.
   The app shows it automatically where it is required.
3. **Application ID.** `com.gevintech.xscanner` in `app/build.gradle.kts` matches the app in Play Console. Don't change it.
4. **Upload key.** `./gradlew :app:bundleRelease` signs the bundle with `upload.jks` and the passwords in
   `keystore.properties`, both next to this README. Git ignores them; keep a backup somewhere safe.
   In a fresh clone, copy both files back first, otherwise the build uses the debug key and Play rejects it:

       storeFile=upload.jks
       storePassword=...
       keyAlias=upload
       keyPassword=...

   Raise `versionCode` in `app/build.gradle.kts` for every upload.
5. **Privacy policy.** `PRIVACY_URL` in `gradle.properties` is the link in Settings. It points at
   `PRIVACY.md` on the `main` branch, so it works once this code is merged there.
6. **Play Console.** `store/LISTING.md` has the listing text, form answers and upload steps, with the
   icon, feature graphic and screenshots beside it.

## Publishing from GitHub

`.github/workflows/x-scanner-play.yml` sends `release/XScanner.aab` to the closed testing track (`alpha`) whenever that file
changes, then creates the Premium subscription in Play Console if it isn't there yet (`ci/play.py`). To publish to
another track, open Actions, X Scanner to Google Play, Run workflow. That button appears once this code is on `main`.

It needs one secret, under the repository's Settings, Secrets and variables, Actions, New repository secret:
`PLAY_SERVICE_ACCOUNT_JSON`, holding the whole JSON key file of the Google Cloud service account.

That account needs the Google Play Android Developer API switched on in its Google Cloud project, and an invitation in
Play Console under Users and permissions, with permission to manage this app's store presence, release it to testing
tracks (and production, if you want that), and manage orders and subscriptions.

To release a new version: raise `versionCode`, run `./gradlew :app:bundleRelease` with the upload key in place, copy
the result to `release/XScanner.aab` and push. The bundle is signed before it gets here, so the upload key never has to
leave your computer. Never commit the key, the passwords or the JSON file: this repository is public.

## How Premium and rewarded ads work

Tools with `pro = true` in `Tools.kt` are open to Premium subscribers, or to anyone for 30 minutes after one ad
(`REWARD_MINUTES` in `ads/Rewards.kt`). If no ad can be loaded, the tool opens once anyway, so the app still works offline.

Full-screen ads can also appear when a document, text result or folder is closed (`AdPace` in `ads/Rewards.kt`): never at the first
break, at most every second one, and at least two minutes after any other ad. They stay off in release builds until
`ADMOB_INTERSTITIAL_ID` is set in `gradle.properties`. Premium removes all ads.

Premium is the Google Play subscription `premium` (`ads/Premium.kt`). `ci/play.py` creates it, or follow the steps in
`store/LISTING.md` by hand. Until it exists, the app offers only ads. Debug builds show sample prices that can't be bought.

## Where things are

| Path | What |
| --- | --- |
| `Tools.kt` | Every tool: name, icon, group, free or Pro |
| `AppViewModel.kt` | Navigation and what each tool does |
| `Settings.kt` | The user's choices and their defaults |
| `data/BookScan.kt`, `ui/Book.kt` | Scanning hundreds of pages in one go |
| `pdf/PdfOps.kt` | Merge, split, reorder, sign, lock, watermark, compress |
| `pdf/Digital.kt` | Digital copy: retypes printed words and keeps the rest as pictures |
| `pdf/Marks.kt` | Text, pen, highlighter and hidden areas |
| `pdf/ImageOps.kt` | Straightening, enhancing, handwriting and watermark removal |
| `data/Library.kt` | Stored documents and folders |
| `ui/` | Screens (`Markup.kt` is the page editor) |

Scanning uses Google's ML Kit document scanner, which needs Google Play services. On phones without it
the app takes a photo and lets the user set the corners by hand.
