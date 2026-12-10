# Privacy

This document describes what the Vezuna source code does with data, as of this repository's current state. It is a technical description, not a legal privacy policy. The prepared publisher policy is [PUBLISHER_PRIVACY_POLICY.txt](docs/PUBLISHER_PRIVACY_POLICY.txt), with website and offline native copies generated from that file. The publisher approved this policy on November 1, 2026, and the exact generated copy is live at https://vezuna.app/privacy. Anyone publishing a build must verify their store disclosures against the exact build they ship.

## Summary

- Health records are stored on the device, encrypted, and isolated per profile.
- App-owned code contains no analytics, telemetry, advertising SDK, account system, or application server. This is not a verified statement that every third-party SDK collects no diagnostic data.
- The Android manifest removes the `INTERNET` permission (`tools:node="remove"`), so the Android app cannot open network connections itself.
- No health-data HTTP client exists in the app source (no `URLSession`, `HttpURLConnection`, or OkHttp usage found in app-owned code).
- AI inference runs locally via Llamatik (llama.cpp). Prompts and answers stay on the device.

## Data the app handles

| Data | Source | Where it goes |
|---|---|---|
| Profiles, lab results, OCR candidates, medications, dose events, allergies, conditions, vaccinations, visits (date, clinician, notes), chat messages, stored documents (with their files, names and tags) | User input and imports | Encrypted vault on the device |
| Imported lab PDFs, photos, camera captures | User-selected or camera | Processed on-device (PDF text extraction, ML Kit / Vision OCR); camera captures staged in app cache until read |
| Stored documents (prescriptions, imaging reports and similar) | User-selected or camera | Never read or OCRed; encrypted into the vault after a local check that the file opens; camera captures staged in app cache until read |
| Heart rate, steps, weight | Health Connect (Android) / HealthKit (iOS), read-only, only after user permission | Encrypted on device |
| Doctor exports (PDF/CSV) and encrypted backups | Generated on demand | The destination the user picks in the system share sheet |
| Language and reminders (dose, low-supply and optional per-visit reminders) | Device settings | Local notifications only; a visit reminder shows the clinician name unless the lock-screen setting hides it. Outside the vault, the app keeps a list of visit id and reminder time pairs (Android app preferences, iOS user defaults) so a reminder is not shown twice. Scheduled iOS visit reminders sit in the system notification store with the clinician, visit time and profile name from when they are scheduled until they are dismissed (a generic text when the lock-screen setting hides names). Android visit alarms hold only ids and times, and the text is built from the vault when the alarm fires. Scheduled dose reminders on both platforms hold medication and profile names the same way |

## Permissions

Android (`composeApp/src/main/AndroidManifest.xml`): `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` (reschedule reminders), `SCHEDULE_EXACT_ALARM`, `INTERNET` (opt-in verified model downloads and opt-in BYOK Cloud AI only), and read-only Health Connect permissions for supported health metrics. Camera is optional (`android.hardware.camera.any` not required).

The merged release manifest inspected on 2026-10-31 also contains SDK-added `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, and the app's signature-protected dynamic-receiver permission. It has no `INTERNET` permission. Store declarations must reflect the merged release manifest and its services, not only the app-owned source manifest.

iOS (`iosApp/Vezuna/`): camera, photo library read for selected images, and HealthKit read (`NSHealthShareUsageDescription`). Health is read only when the user requests an import.

## Storage and protection

- Android: AES-256-GCM key in Android Keystore. `allowBackup="false"`, and `data_extraction_rules.xml` excludes all domains from cloud backup and device transfer.
- iOS: AES-GCM via CryptoKit. Vault and model files live under the app's Application Support directory (`Vezuna/`) with `NSFileProtectionComplete` for model and export files; vault data files use `NSFileProtectionCompleteUntilFirstUserAuthentication` so lock-screen dose actions work after the first unlock. The trade-off: vault files are readable by the OS while the device is locked after first unlock, but their contents stay AES-GCM encrypted with a key the Keychain only releases after first unlock. `AppFileStorage` and `IosModelFileStore` also set the exclude-from-backup flag on directories and files they write through those helpers. `IosSecureVault` itself sets only file protection, so its backup exclusion rests on the parent `Vault` directory being prepared by `AppFileStorage`. The vault master key is a 32-byte Keychain item (`kSecClassGenericPassword`, service `app.vezuna.vault`, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, not synchronizable). The Keychain write is add-only and never replaces an existing key; if the key cannot be read (for example while the device is locked) the app waits instead of creating a new one. An older key file is copied into the Keychain once and deleted only after the read-back matches and a stored vault file decrypts with the Keychain key; until then it stays in place, and if the Keychain write fails it keeps being used and migration retries next launch. A confirmed vault reset first archives the old key as a separate Keychain item (`master-key-archived-<time>`, same accessibility), then quarantines the data. Existing vault files written by older builds are relaxed to `completeUntilFirstUserAuthentication` on first access. The entitlements declare app group `group.app.vezuna`; no source use of the shared group container was found. None of this has been independently audited.
- Backups created in the app are passphrase-protected portable files (one profile with its vitals but without files, or the whole household with vitals, original report files and stored documents, up to 24 MB) that restore on another device. Older same-device backups still open on the device that made them. Vezuna cannot recover a lost passphrase. See [SECURITY.md](SECURITY.md#known-limits-read-before-reporting).

Encryption does not protect data once the user exports or shares it. Shared PDFs and CSVs are plaintext.

## Network and third parties

The app itself does not send health data anywhere. Platform and store services still run on the device and have their own privacy terms:

- Google Play (free app distribution, Play Asset Delivery for model packs) and Apple App Store (free app distribution, Apple-hosted assets). Vezuna is completely free with no paid features, ads, or license gating. Store services are not given health records by app code.
- Google ML Kit text recognition is used for Android OCR. Its Latin model is bundled with the dependency; Google's ML Kit terms apply.
- Health Connect, HealthKit, and the system share sheet.

Because the Android build has no `INTERNET` permission, store-side delivery happens through the Play Store app, not through the app's own connection. The iOS build has no equivalent manifest guarantee: app-owned iOS code is checked locally by `scripts/check-ios-network.sh` (part of `scripts/check-all.sh`), which is a name-pattern heuristic over app-owned iOS and shared source (comments stripped) and build files. It looks for known networking API and library names and has a short, justified allowlist. It scans source only; it does not cover system frameworks or third-party SDK behavior, and no full iOS network audit has been done.

Google's [ML Kit data-disclosure guidance](https://developers.google.com/ml-kit/android-data-disclosure) describes SDK diagnostic and usage data. The merged debug APK was inspected on 2026-10-31 and has no `INTERNET` permission, but that inspection does not establish every SDK or platform service's behavior. Verify the exact release dependency versions, effective settings, and runtime behavior before answering the stores' data-collection questions. Do not infer a final "no data collected" declaration from this document.

## Medical content

Vezuna organizes records the user provides. It does not diagnose, recommend treatment, or change doses. OCR output stays an unconfirmed draft until the user confirms it. Local AI answers are generated text and can be wrong.

## Deleting data

Removing the app deletes its sandbox, including the vault and downloaded models. Files the user exported or shared elsewhere are not touched.

## Contact

Use GitHub issues for privacy questions and GitHub private vulnerability reporting for security issues. See [SECURITY.md](SECURITY.md). No privacy email address is provided.
