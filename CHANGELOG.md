# Changelog

Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). No release has been published or tagged yet.

## [Unreleased]

Current state of the working tree (`versionName` 1.0, `versionCode` 1):

### Added

- Optional relationship labels on household profiles, stored with the profile and included in backups.

- User-entered allergies and intolerances, conditions and history, and vaccinations: kept as written per profile, included in backups, and selectable as PDF and CSV sections. Never inferred from results and not sent to the assistant.
- Visits per profile (#101): upcoming and past, with date, time, clinician and notes, editable and deletable, stored in the encrypted vault and included in backups. An optional per-visit reminder is scheduled locally on the device (same mechanism as dose reminders) and cancelled when the visit is deleted or the reminder switched off; nothing is sent over the network.
- Kotlin Multiplatform shared module (`shared/`) with Compose Multiplatform UI, domain logic, encrypted-vault contract, model lifecycle, comparisons, and PDF/CSV export.
- Android app (`composeApp/`): encrypted persistence (Android Keystore AES-256-GCM), ML Kit and PDF text import, Health Connect read, medication reminders, Play LVL gate, Play Asset Delivery loader, native sharing.
- iOS app (`iosApp/`): SwiftUI shell, CryptoKit AES-GCM with file protection, HealthKit read, PDFKit/Vision import, reminders, StoreKit gate, hosted-asset loader, native sharing.
- Household profiles with per-profile data isolation, lab history, trends, and unconfirmed-OCR review with duplicate prevention.
- Local GGUF inference through Llamatik, with SHA-256 verification of model files.
- English, Portuguese, and Spanish localization.
- Vezuna brand kit integration (logo, icons, tokens, Noto Sans).
- Reference lab-text importer, synthetic fixtures, and localization/brand check scripts under `tools/`.
- Laboratory-history PDF rebuilt to the print spec: vector logo, 11 pt minimum text, paginated tables with repeated headers, charts at real date spacing with labelled values, first/previous changes, A4/Letter and grayscale options, EN/PT/ES. Known limit: the PDF is untagged on Android and iOS (no structure tree); the value tables are the charts' text alternative.
- Open-source documentation: CONTRIBUTING, SECURITY, PRIVACY, THIRD_PARTY_NOTICES, architecture and development guides, and the MIT `LICENSE` for source code (fonts, brand, and dependencies keep their own terms).

- Document vault: encrypted storage for prescriptions, imaging reports and similar files with free-text tags, kept apart from lab records and never read. Household backups carry the files; single-profile backups keep names and tags only.

### Changed

- Expanded the on-device AI model catalog (`model-packs.json`) to five SHA-256-verified GGUF packs spanning Qwen 2.5 (`0.5B`, `1.5B`) and Google Gemma (`Gemma 3 1B`, `Gemma 3 4B`, `Gemma 4 E2B`) with verified HTTPS streaming downloads alongside Play Asset Delivery (`vezuna_ai`).
- Added opt-in BYOK Cloud AI support in Assistant settings for Anthropic (Claude), OpenAI, and custom OpenAI-compatible endpoints (HTTPS or loopback localhost only), with API keys encrypted inside `SecureVault`, explicit consent before any cloud request, and updated privacy policy and `INTERNET` permission.
- Added living botanical UI polish: per-leaf swaying `AnimatedFoliage` in root headers, directional screen/tab transitions, spring press feedback, floating empty-state art, animated feedback toasts, and pulsing AI streaming indicators (all honoring reduced-motion / `LocalVitaAnimationsEnabled`).
- Hardened OCR numeric overflow parsing, medication refill integer overflow clamping, analyte conversion/unit-normalization finiteness, and large-value duplicate fingerprinting with edge-case unit test coverage.
- Configured Android on-device AI model catalog (`model-packs.json`) and Play Asset Delivery pack (`vezuna_ai`) for `Qwen2.5-1.5B-Instruct-Q4_K_M` (Apache-2.0, ~1.12 GB) with Android load admission and `scripts/build-android.sh` model staging defaults.
- Updated `com.llamatik:core` to `2.6.0`, Gradle wrapper to `9.9.3`, and `androidx.lifecycle:lifecycle-runtime-ktx` to `2.11.1`, with refreshed runtime license inventories and notices.
- Reminder privacy is available from More even before any medications are added.
- Report PDF reading progress and honor cancellation while reading embedded text.
- Android imports stop reading a source after the 64 MiB limit plus one byte.
- Group filtered confirmed lab results by report in the Records results view.
- PDF reports show their export date in the first-page header as well as the footer.
- Android model and controller state now lives in an Activity ViewModel, surviving configuration changes (in-flight controller work keeps running through rotation) and unloading the native model when the session is cleared.
- Android OCR instrumentation test now uses only the synthetic image in `composeApp/src/androidTest/assets/` and a PDF generated at run time from fictional text. The PDF test checks page count and extracted text only; it does not assert whether text came from embedded PDF text or the OCR fallback. The test no longer reads private reports, and the `androidTest` asset sources for `samples/lab-reports` and `build/qa/ui` were removed from `composeApp/build.gradle.kts`.
- `tools/lab_importer/test_importer.py` is synthetic-only: the optional private-sample test class was removed, so no test reads `samples/`.

### Known limits

- Android model catalog is configured for `qwen2.5-1.5b-instruct-q4_k_m` via Play Asset Delivery (`vezuna_ai`); iOS hosted asset delivery (`iosAssetPackId`) remains unconfigured until App Store hosted packs are set up.
- Store licensing, Play Asset Delivery download, HealthKit, Health Connect, camera, notification timing, OCR quality, and on-device model performance require physical-device validation per release candidate (`docs/DEVICE_VALIDATION.md`).
- No iOS simulator runtime was available during development; the iOS app compiles but has not been launched.
- iOS minimum is 18.5 because the Skiko ICU object requires it; iOS 16.6–18.4 is unsupported.
- Cross-device backup recovery is not implemented.
- No independent security or accessibility audit.
