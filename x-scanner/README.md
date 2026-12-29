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

## How rewarded ads work

Tools with `pro = true` in `Tools.kt` are opened by watching one ad, which opens all of them for an hour
(`REWARD_MINUTES` in `ads/Rewards.kt`). Scanning, editing, merging, signing, locking and sharing are always free.
If no ad can be loaded, the tool opens once anyway, so the app still works offline.

## Where things are

| Path | What |
| --- | --- |
| `Tools.kt` | Every tool: name, icon, group, free or Pro |
| `AppViewModel.kt` | Navigation and what each tool does |
| `Settings.kt` | The user's choices and their defaults |
| `data/BookScan.kt`, `ui/Book.kt` | Scanning hundreds of pages in one go |
| `pdf/PdfOps.kt` | Merge, split, reorder, sign, lock, watermark, compress |
| `pdf/Marks.kt` | Text, pen, highlighter and hidden areas |
| `pdf/ImageOps.kt` | Straightening, enhancing, handwriting and watermark removal |
| `data/Library.kt` | Stored documents and folders |
| `ui/` | Screens (`Markup.kt` is the page editor) |

Scanning uses Google's ML Kit document scanner, which needs Google Play services. On phones without it
the app takes a photo and lets the user set the corners by hand.
