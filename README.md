# Receipt Relief

A private Android app for people in Ireland to photograph receipts, read them on the phone, and
track what they can claim back from Revenue: health expenses, non-routine dental (Med 2), nursing
home fees, the Rent Tax Credit, college tuition fees and remote working bills.

Everything stays on the phone. The app has no internet permission, its database and photos are
encrypted with keys in the Android Keystore, and it is excluded from Google backups.

## What it does

- **Scan** with Google's document scanner (auto crop), or import a photo or PDF.
- **Reads the receipt offline** with PaddleOCR's open PP-OCRv6 models (Apache 2.0, included in the
  app), whichever way up the photo is, and fills in provider, date, amount and the likely relief.
  Anything it can't read is left empty for you. You check and save.
- **Totals per tax year** with an estimated refund for each relief, for the current year and the
  four years before (Revenue's four-year rule).
- **Deadline reminders** in December for the oldest open year, and in January for last year.
- **Export** a ZIP per year: every receipt as a JPEG under 2 MB (ready for the Receipts Tracker
  in myAccount), a CSV and a summary PDF.
- **Health records** tab for prescriptions, results and letters, not counted in any total.
- **App lock** with fingerprint, face or PIN; screenshots blocked.

Refund figures are estimates, not tax advice.

## Install

On the phone, sign in to GitHub in Chrome, open **Releases**, and download the `.apk` from the
latest one (allow Chrome to install unknown apps when asked). It needs a 64-bit ARM phone.

Release APKs are signed with one permanent key, so each installs over the last and keeps your
receipts. APKs from GitHub Actions use a throwaway key: they are only a build check, and Android
won't install them over a release.

To sign a release, put a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) in the project root and run `./gradlew :app:assembleRelease`. Never commit the key.

## Build locally

Android Studio (Ladybug or newer), or `./gradlew :app:assembleDebug` with the Android SDK
(compile SDK 35) and JDK 17. `./gradlew :core:test` runs the receipt-reader and calculator tests.

## Layout

- `core/` pure Kotlin: text recognition, receipt text parser, relief calculator, deadlines (unit tested).
- `app/` Android: Compose UI, Room + SQLCipher storage, document scanning, PaddleOCR via ONNX Runtime, export,
  WorkManager reminders, biometric lock.
