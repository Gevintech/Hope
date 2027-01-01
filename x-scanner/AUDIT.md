# X Scanner 1.5.1 audit

Date: 1 January 2027. The app is native Kotlin with Jetpack Compose, not Flutter.

## Problems found

| # | Severity | Problem | Status |
| --- | --- | --- | --- |
| 1 | High | The privacy policy address returns "not found" until this branch is merged into `main` | Needs the owner |
| 2 | High | One damaged photo stopped a whole book from being saved | Fixed, tested |
| 3 | Medium | A damaged file index could crash the app each time it started | Fixed, tested |
| 4 | Medium | A malformed "open with" or "share" request from another app could crash it | Fixed, tested |
| 5 | Medium | An ad consent form that never answered left "Loading ad" on screen for good | Fixed: gives up after 2 minutes. Not reproduced |
| 6 | Medium | Two broad keep rules kept unused PDF code from being shrunk and renamed | Fixed, checked in the release build |
| 7 | Low | A specially written address got past the check that refuses the app's own shared files | Fixed, tested |
| 8 | Low | If the scanner answered after the screen had closed, the app could crash | Fixed. Not reproduced |
| 9 | Low | Photos from abandoned scans stayed in the cache | Fixed: removed after an hour. Not tested |
| 10 | Low | Some failed changes and refused requests were not caught | Fixed. Not reproduced |
| 11 | Informational | Newer versions of several libraries exist | Left alone: no known need |

## Checked, no problem found

- Signed with the existing upload key. Application ID unchanged. Version code 10.
- Target API 36, minimum 24. 64-bit libraries included, and aligned for 16 KB pages.
- No secrets or keys in the code or the git history. No unencrypted web addresses are contacted.
- Permissions: camera, internet, network state, plus what Google's ad and billing libraries add.
- No other app can open anything except the main screen. Exported library parts need system permissions.
- Test ads in debug builds only; the real ad IDs in release builds only.
- Android lint: no errors.
- App code is 9.1 MB, under the 10 MB at which Google's February 2027 rule starts to apply. 97.9% of the classes left after shrinking are renamed. Google's own three percentages appear in Play Console, in the App bundle explorer.

## Tests

- 35 of 35 automated tests passed on Android 10 (debug build). Three are new.
- Release build on Android 7 with 1.5 GB of memory: start, digital copy, locking, wrong and right password, no internet, and camera refused. No crash.

## Not tested

- Android 15 and 16: the emulator didn't finish starting. Alignment for 16 KB pages was checked in the files, not by running the app.
- A real phone: Google's scanner, real ads, real purchases and the camera.
- Memory use against Google's February 2027 limits. Android vitals in Play Console shows it once people use the app.
