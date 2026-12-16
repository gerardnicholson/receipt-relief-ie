# Receipt Relief

A private Android app for people in Ireland to photograph receipts, read them on the phone, and
track what they can claim back from Revenue: health expenses, non-routine dental (Med 2), nursing
home fees, the Rent Tax Credit, college tuition fees and remote working bills.

Everything stays on the phone. The app has no internet permission, its database and photos are
encrypted with keys in the Android Keystore, and it is excluded from Google backups.

## What it does

- **Scan** with Google's document scanner (auto crop), or import a photo or PDF.
- **Reads the receipt offline** with ML Kit text recognition and fills in provider, date, amount
  and the likely relief. You check and save.
- **Totals per tax year** with an estimated refund for each relief, for the current year and the
  four years before (Revenue's four-year rule).
- **Deadline reminders** in December for the oldest open year, and in January for last year.
- **Export** a ZIP per year: every receipt as a JPEG under 2 MB (ready for the Receipts Tracker
  in myAccount), a CSV and a summary PDF.
- **Health records** tab for prescriptions, results and letters, not counted in any total.
- **App lock** with fingerprint, face or PIN; screenshots blocked.

Refund figures are estimates, not tax advice.

## Install

Every push to `main` builds an APK on GitHub Actions. Open the latest run under **Actions → Build
APK**, download `receipt-relief-apk`, unzip it, copy the `.apk` to your phone and open it (allow
"Install unknown apps" for your file manager when asked).

## Build locally

Android Studio (Ladybug or newer), or `./gradlew :app:assembleDebug` with the Android SDK
(compile SDK 35) and JDK 17. `./gradlew :core:test` runs the receipt-reader and calculator tests.

## Layout

- `core/` pure Kotlin: receipt text parser, relief calculator, deadlines (unit tested).
- `app/` Android: Compose UI, Room + SQLCipher storage, ML Kit scanning and OCR, export,
  WorkManager reminders, biometric lock.
