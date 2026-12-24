# X Scanner

PDF and document scanner for Android. No accounts: documents are stored and processed on the phone.
Kotlin, Jetpack Compose, Android 7.0 (API 24) and up.

## Build

    ./gradlew :app:assembleDebug        # app/build/outputs/apk/debug
    ./gradlew :app:assembleRelease      # smaller and faster
    ./gradlew :app:connectedAndroidTest # PDF, clean-up and OCR tests, needs a phone or emulator

Or open the `x-scanner` folder in Android Studio.

## Before you publish

1. **AdMob.** Create an app and a *Rewarded* ad unit at admob.google.com, then put both IDs in
   `gradle.properties` (`ADMOB_APP_ID`, `ADMOB_REWARDED_ID`). Until then the app shows Google's
   test ads, which earn nothing. Debug builds always use test ads.
2. **Consent form.** In AdMob, under Privacy & messaging, publish the European regulations message.
   The app shows it automatically where it is required.
3. **Application ID.** `com.xscanner.app` in `app/build.gradle.kts` is a placeholder. Choose your own;
   it can't change after the first release.
4. **Upload key.** Create a key and a `keystore.properties` file next to this README (git ignores both):

       storeFile=upload.jks
       storePassword=...
       keyAlias=upload
       keyPassword=...

   Then run `./gradlew :app:bundleRelease`. Without it, release builds carry the debug key and Play rejects them.
5. **Play Console.** You need a privacy policy URL, "Contains ads" switched on, and a Data safety form
   that declares what AdMob (device and advertising IDs) and ML Kit (usage diagnostics) collect.
   Documents never leave the phone.

## How rewarded ads work

Tools with `pro = true` in `Tools.kt` are opened by watching one ad, which opens all of them for an hour
(`REWARD_MINUTES` in `ads/Rewards.kt`). Scanning, merging, signing, locking and sharing are always free.
If no ad can be loaded, the tool opens once anyway, so the app still works offline.

## Where things are

| Path | What |
| --- | --- |
| `Tools.kt` | Every tool: name, icon, group, free or Pro |
| `AppViewModel.kt` | Navigation and what each tool does |
| `pdf/PdfOps.kt` | Merge, split, reorder, sign, lock, watermark, compress |
| `pdf/ImageOps.kt` | Straightening, enhancing, handwriting and watermark removal |
| `data/Library.kt` | Stored documents and folders |
| `ui/` | Screens |

Scanning uses Google's ML Kit document scanner, which needs Google Play services. On phones without it
the app takes a photo and lets the user set the corners by hand.
