# Google Play Store Visual Assets

All images in this directory are generated from Vezuna's synthetic design fixture (`Ana Silva`, `Example Laboratory`) with zero personal data and verified against Google Play Console specifications.

## Included Assets

| Play Console Slot | Dimensions | Format | Files |
| --- | --- | --- | --- |
| App icon | `512 × 512` | PNG | `icon-512x512.png` |
| Feature graphic | `1024 × 500` | 24-bit RGB PNG | `<locale>/feature-graphic-1024x500.png` |
| Phone screenshots (6 per locale) | `1080 × 1920` (9:16) | 24-bit RGB PNG | `<locale>/phone/01..06-*.png` |
| 7-inch tablet screenshots (2 per locale) | `1200 × 1920` | 24-bit RGB PNG | `<locale>/tablet-7in/01..02-*.png` |
| 10-inch tablet screenshots (2 per locale) | `1920 × 1200` (16:10) | 24-bit RGB PNG | `<locale>/tablet-10in/01..02-*.png` |

Locales: `en-US`, `pt-BR`, `es-ES`.

## Publishing with Expo / EAS Submit

`eas submit` (`pnpm run submit:android -- composeApp/build/outputs/bundle/release/composeApp-release.aab`) uploads the signed Android App Bundle (`.aab`) configured in `eas.json` and `app.json`. Google Play Console listing graphics (icon, feature graphic, phone and tablet screenshots) are uploaded directly in **Play Console → Grow → Store presence → Main store listing** (or via Fastlane Supply) for each localization.

## Regenerating

```sh
python3 tools/release/generate_play_store_assets.py <raw-fixture-screenshots-dir> docs/store/google-play
```
