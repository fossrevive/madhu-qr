# Madhu QR

Standalone, zero-permission Android screen & image QR decoder (`io.github.fossrevive.qr`, ~1–2 MB target, `GPL-3.0-or-later`).

## Capabilities
- **ZXing 3.5.3 Offline Multi-QR Decoder**: Decodes QR codes and barcodes strictly in memory.
- **Zero Invasive Permissions**: No `CAMERA`, `STORAGE`, or `INTERNET`; optional screenshot-only `AccessibilityService` (`canRetrieveWindowContent="false"`, `canTakeScreenshot="true"`).
- **Entry Points**:
  - `VoiceInteractionSession` / `madhu-assistant` in-RAM `ContentProvider.openPipeHelper` PNG pipe (`dev.madhu.action.SCAN_SCREEN_QR`)
  - Quick Settings Tile (`QrTileService`) using zero-popup Accessibility Screenshot or Shizuku first, native `showDialog` delay picker (or instant predefined tap toggle), and explicit `MediaProjection` fallback with `FLAG_SECURE` notice
  - Optional `Shizuku` `screencap -p` hook
  - Standard `android.intent.action.SEND` (`image/*`) share target
- **In-App Suggestions Box**: Zero-permission `mailto:` trigger (configured via single-variable `FEEDBACK_EMAIL`) plus Telegram/GitHub/Copy handoff.

## Consuming `madhu-contract`
`madhu-contract` is mounted at `libs/madhu-contract` via Git submodule and Gradle `includeBuild("libs/madhu-contract")`.

## Static Verification
```bash
python tools/check_static_gates.py
python -m unittest discover -s tools -p "test_*.py" -v
```
