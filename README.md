# Direct for Android

A small Android app that keeps the regular [Direct](https://www.galker.com/software/direct.html) page running on the phone, so that messages arrive while the page is not on the screen.

The app has no message screen, no protocol and no copy of Direct of its own. It loads the page from its regular address and shows that same page.

## What it does

- A foreground service keeps the page running and starts it again after a restart of the phone.
- When the number of unread messages rises, a notification is shown and Direct opens. Opening over another app needs the permission "display over other apps"; without it only the notification is shown. Neither shows the text of a message.
- Files received in Direct are saved to the Downloads folder.
- The settings screen of the agent shows the permissions, the version and a measurement of the connection's stability.
- The app holds no key, password or address of a room. What Direct stores stays in the app's private storage and is not backed up.

## Versions

A push to `main` that changes the app runs the tests, builds a signed APK and publishes a Release with `Direct.apk` and `version.json`. The version is `direct.versionBase` in `gradle.properties` plus the run number. The app checks the latest Release, compares the SHA-256 and hands the file to the system installer, which asks the user.

The workflow needs four repository secrets: `DIRECT_KEYSTORE_B64`, `DIRECT_KEYSTORE_PASSWORD`, `DIRECT_KEY_ALIAS`, `DIRECT_KEY_PASSWORD`.

## Build

JDK 17 or newer, Android SDK 35, Gradle 8.13: `gradle :app:testDebugUnitTest :app:assembleDebug`

Android 11 or newer. No library besides the Kotlin standard library.

BSD 3-Clause License, see `LICENSE.txt`.
