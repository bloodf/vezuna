<p align="center">
  <img src="brand/social/github-1280x640.png" alt="Vezuna. Your health, in one place." width="960" />
</p>

# Vezuna

<p align="center">
  <strong>Your household's health records, together on your phone.</strong><br />
  Lab reports, medication routines, Google Health Connect &amp; Apple Health vitals, and optional local or BYOK AI — encrypted on your device.<br />
  <a href="https://vezuna.app"><strong>vezuna.app</strong></a> (<a href="https://vezuna.app">English</a> · <a href="https://vezuna.app/pt-br">Português</a> · <a href="https://vezuna.app/es">Español</a>)
</p>

<p align="center">
  <a href="#see-the-app">See the app</a> ·
  <a href="#what-vezuna-includes">Features</a> ·
  <a href="#optional-ai-on-your-terms">Optional AI</a> ·
  <a href="#your-records-stay-on-your-device">Privacy</a> ·
  <a href="#build-it-or-help-out">Build or contribute</a>
</p>

Keep a separate encrypted profile for each person in your household. Import a lab report via camera, photo, or PDF, verify every extracted value before saving, track medications with private local reminders, import read-only vitals from Google Health Connect or Apple Health, and export clean PDF or CSV summaries for your next appointment.

> Vezuna is open source (MIT) and in **release preparation**, with Android as the first-release priority and a native iOS app in development. There is no stable store release or public store download link yet. See the [release guide](docs/RELEASING.md) for remaining store checks.

## See the app

Full-height captures from the redesigned Android Compose app (`DesignFixture`, synthetic **Ana Silva** household), showing the Living Color design system, **Plus Jakarta Sans** + **Noto Sans** typography, scroll-under Deep Pine headers, live-blurred frosted glass Floating Botanical Dock, and Dark mode. Select any image to view it at full size.

<table>
  <tr>
    <th>Today (Light)</th>
    <th>Records &amp; Vault</th>
    <th>Care &amp; Reminders</th>
  </tr>
  <tr>
    <td align="center"><a href="docs/images/android-home.png"><img src="docs/images/android-home.png" alt="Vezuna Today screen in Light mode for synthetic profile Ana Silva with Vitamin D next-dose card, upcoming reminders, pending review banner, and frosted glass dock" width="250" /></a></td>
    <td align="center"><a href="docs/images/android-labs.png"><img src="docs/images/android-labs.png" alt="Vezuna Records screen showing 3 values to review, document vault, allergies, conditions, vaccinations, visits, and search filters" width="250" /></a></td>
    <td align="center"><a href="docs/images/android-care.png"><img src="docs/images/android-care.png" alt="Vezuna Care screen showing daily Vitamin D schedule, Mark as taken button, alarm status, and active medications" width="250" /></a></td>
  </tr>
  <tr>
    <th>Trends</th>
    <th>AI &amp; Models</th>
    <th>Today (Dark)</th>
  </tr>
  <tr>
    <td align="center"><a href="docs/images/android-trends.png"><img src="docs/images/android-trends.png" alt="Vezuna Trends screen showing Labs and Device switcher, date range filters, and Hemoglobin, Hepatitis B, and LDL cholesterol cards" width="250" /></a></td>
    <td align="center"><a href="docs/images/android-ai.png"><img src="docs/images/android-ai.png" alt="Vezuna AI models screen highlighting Gemma 4 E2B Flagship with Best for this device badge and device RAM recommendation" width="250" /></a></td>
    <td align="center"><a href="docs/images/android-dark.png"><img src="docs/images/android-dark.png" alt="Vezuna Today screen in Deep Pine Dark mode with glowing mint frosted glass dock" width="250" /></a></td>
  </tr>
</table>

More captures, Portuguese screens, and full provenance live at **[vezuna.app/screens](https://vezuna.app/screens)** and **[docs/images/README.md](docs/images/README.md)**. These captures use synthetic records only and do not establish iOS runtime behavior or store availability.

## What Vezuna includes

- **Separate household profiles:** Switch between family members without mixing lab reports, medications, vitals, or documents.
- **Draft-first lab report import &amp; OCR:** Import PDFs, photos, or camera scans offline. Review and edit every test name, value, unit, date, and reference range before confirming.
- **Structured health history &amp; document vault:** Store confirmed lab results, allergies, conditions, vaccinations, visits, and original source documents.
- **Medication schedules &amp; private local reminders:** Per-profile schedules with Taken / Skip / Snooze actions, 30-day adherence, supply tracking, dose history, and optional lock-screen medication name hiding. Uses auto-dismissing toasts and inline status cards instead of intrusive popups.
- **Comprehensive Google Health Connect &amp; Apple Health sync (read-only):** Optional import across **14+ health metrics** — steps, heart rate, weight, blood pressure (systolic &amp; diastolic), blood oxygen (SpO2), sleep duration, resting heart rate, blood glucose, body temperature, respiratory rate, active calories, distance, height, and body fat. Partial permission grants are supported.
- **Unit-safe Trends:** Compare confirmed lab results and device vitals over time; incompatible units are never plotted on the same axis.
- **Doctor-ready exports &amp; Emergency Card:** One-tap Emergency Card plus PDF (tables &amp; charts) and CSV exports shared via your phone's system share sheet.
- **Portable passphrase-encrypted backups:** Back up one profile or the entire household with original files (up to 24 MB) using a 12+ character passphrase.
- **Biometric / passcode App Lock:** Locks on open and after 5 minutes in the background (`FLAG_SECURE` screenshot blocking on Android; inactive-scene cover on iOS).
- **Living Color UI:** Plus Jakarta Sans + Noto Sans typography, animated botanical foliage, bespoke illustrations, scroll-under Deep Pine headers, and a live-blurred frosted glass Floating Botanical Dock in Light and Dark themes.
- **Multilingual:** English, Brazilian Portuguese (`pt-BR`), and Spanish (`es`).

## Optional AI, on your terms

AI is completely optional and off by default. Core records, reminders, trends, exports, and backups never depend on an AI model or internet connection.

- **On-device GGUF catalog (5 SHA-256-verified models via Llamatik 2.6.0):**
  - **Qwen 2.5 0.5B · Lite** &amp; **Qwen 2.5 1.5B · Balanced** (`Apache-2.0`)
  - **Gemma 3 1B · Fast** &amp; **Gemma 3 4B · Pro** (`Gemma`)
  - **Gemma 4 E2B · Flagship** (`Apache-2.0`)
  - Automatically recommends the best model for your device's RAM and storage, downloads with an inline progress bar (no blocking popups), and checks RAM admission before loading.
- **Opt-in BYOK Cloud AI:**
  - Connect your own API key for **Anthropic**, **OpenAI**, or any **HTTPS OpenAI-compatible** endpoint (localhost permitted for local servers).
  - Keys are encrypted in Android Keystore / iOS Keychain, with live `/v1/models` discovery, per-task model routing (`Quick Q&A`, `Lab analysis`, `Summaries`), direct device-to-provider HTTPS (zero Vezuna proxy), and explicit per-prompt record selection.

Vezuna organizes personal health records. It does not diagnose, recommend treatment, or change doses.

## Your records stay on your device

Health records are encrypted locally (Android Keystore AES-256-GCM; iOS CryptoKit AES-GCM) and separated by profile. Vezuna has **no account system, no Vezuna server, no analytics, and no ads**.

On Android, `android.permission.INTERNET` is declared **strictly** for opt-in verified GGUF model downloads and opt-in BYOK Cloud AI API calls; when unused, zero network requests occur. Plaintext PDF/CSV exports and shared files leave the vault when you share them. Keep backup passphrases safe — Vezuna cannot recover them.

Read [PRIVACY.md](PRIVACY.md) for storage architecture, backup limits, and third-party behavior. The project makes no independent security-audit or clinical-validation claim. Report vulnerabilities privately through [SECURITY.md](SECURITY.md) without posting real health records.

## Build it or help out

Vezuna uses **Kotlin Multiplatform + Compose Multiplatform** (`shared/`), with native Android (`composeApp/`) and Xcode iOS (`iosApp/`) integrations, plus an Astro marketing &amp; documentation website (`website/`).

1. Read [CONTRIBUTING.md](CONTRIBUTING.md). Use synthetic data only in issues, fixtures, and screenshots.
2. Follow [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) for SDKs (JDK 17, Android SDK API 37, Xcode iOS 18.5+, Python 3, pnpm).
3. Run the fast checks from the repository root:

```bash
python3 tools/localization/check_localization.py
python3 tools/branding/check_brand.py
python3 tools/lab_importer/test_importer.py
sh scripts/check-privacy.sh
```

Build and test the app and website:

```bash
./gradlew :shared:jvmTest :composeApp:testDebugUnitTest :composeApp:assembleDebug
cd website && pnpm install --frozen-lockfile && pnpm run build && pnpm test
```

<details>
<summary>Repository layout</summary>

| Path | What's here |
| --- | --- |
| [`shared/`](shared/) | Shared Kotlin Multiplatform domain logic, Compose UI, Living Color theme, localization (`en`/`pt`/`es`), import review, trends, vault contracts, local &amp; BYOK AI, and PDF/CSV exporters. |
| [`composeApp/`](composeApp/) | Android app (`app.vezuna`), Android Keystore encrypted vault, ML Kit OCR, Google Health Connect (14 read-only metrics), exact/inexact reminders, Play Asset Delivery / HTTPS verified model loader. |
| [`iosApp/`](iosApp/) | Xcode iOS app (`app.vezuna`), SwiftUI shell, CryptoKit vault, Vision/PDFKit OCR, Apple HealthKit (15 read-only types), and native sharing. |
| [`website/`](website/) | Static Astro marketing site &amp; Pagefind documentation deployed to [`https://vezuna.app`](https://vezuna.app). |
| [`tools/`](tools/) | Importer, localization, branding, and release verification scripts. |
| [`fixtures/lab_importer/`](fixtures/lab_importer/) | Synthetic lab importer fixtures and regression tests. |

</details>

## More project guides

- [Live website &amp; docs (`vezuna.app`)](https://vezuna.app) · [Português](https://vezuna.app/pt-br)
- [Architecture and data flow](docs/ARCHITECTURE.md) and [local CI checks](docs/LOCAL_CI.md)
- [Release guide](docs/RELEASING.md) and [changelog](CHANGELOG.md)
- [Privacy policy](PRIVACY.md) and [third-party notices](THIRD_PARTY_NOTICES.md)

## Open source and licensing

Vezuna source code is [MIT licensed](LICENSE). Original Vezuna artwork is [MIT licensed](brand/LICENSE) without trademark rights.

Fonts (**Plus Jakarta Sans** and **Noto Sans** under SIL OFL 1.1), dependencies, SDKs, model weights, and prebuilt native libraries (including Llamatik) retain their own licenses and terms. Read [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) before distributing a build. Open-source licensing and future paid store distribution (`US$9.99`) are separate.
