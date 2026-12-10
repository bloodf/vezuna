# README image provenance

The README banner is original artwork from `brand/social/github-1280x640.png`, licensed under `brand/LICENSE`.

The Android gallery consists of real Compose captures taken on an Android physical device (API 37) running the `app.vezuna` debug build in `DesignFixture` mode (`--ez fixture true`), cropped only of the system status bar and navigation gesture pill. Every profile, lab result, medication, and vital shown is synthetic (`Ana Silva` fictional household).

| Repository file | Route | Theme |
| --- | --- | --- |
| `android-home.png` | `Dashboard` (Today) | Light |
| `android-labs.png` | `Labs` (Records) | Light |
| `android-care.png` | `Medications` (Care) | Light |
| `android-trends.png` | `Trends` | Light |
| `android-ai.png` | `Models` (AI & models) | Light |
| `android-settings.png` | `More` | Light |
| `android-dark.png` | `Dashboard` (Today) | Dark |

To refresh the gallery, launch the debug app with `--ez fixture true --es route <Route>`, inspect every capture to verify synthetic data only, and crop system bars cleanly. Never substitute real medical records. These images do not establish iOS runtime behavior, release signing, or store availability.
