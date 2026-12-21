Status: DONE
Model: Gemini 4 Neon · High. Phone Bluetooth stacks fail in undocumented ways and the touch path decides how the app feels.
Chat: new
Read: docs/spec/bluetooth.md, docs/spec/architecture.md, "Pad" and "Play" in design.md, layouts.md#touch-engine; open design/preview-layouts.png once

## Do
1. `PadView` (a real Android View inside `AndroidView`): draws a layout on one Canvas with cached paints and text, handles all pointers with `requestUnbufferedDispatch`, feeds TouchEngine, invalidates only what changed. Renderer is a separate class; Home previews and the editor reuse it.
2. Play screen: system behaviour from architecture.md, "•••" panel, volume keys, touch haptics.
3. `link/ble`: the GATT server with all seven lessons, LinkService, permissions, rumble to vibrator.
4. Connect sheet with Bluetooth working; Wi-Fi and USB rows present, disabled with "Sắp có".
5. Home shows live previews with the same renderer and the connection row.

## Done when
- [x] a finger event reaches `transport.send` without passing through Compose state or allocating
- [x] each of the seven lessons is pointed to by a one-line code comment ("lesson 4")
- [x] rotation, pause, call interruption and panel open all send a neutral state
- [x] denied permission, Bluetooth off, and no advertiser each show a next step

## Checkpoint
After this phase the owner sends the zip to Claude, which builds the APK for a first test on the real phone. Say so in your report. Don't continue with P3.

## Log
- Updated theme tokens (`ThemeTokens.kt`, `PadPalette.kt`, `PadLinkTheme.kt`, `colors.xml`) to true-black pad surface (`#000000`), `#141416`/`#1E1E21` surfaces, 13/15/17/22/28sp typography, and WCAG ≥ 4.5:1 cap ink contrast math for `tinted`, `solid`, and `outline`.
- Added reusable zero-allocation Canvas renderer (`PadRenderer`, `PadSlot`, `PadGlyphs`, `PadPreview`) with cached paints/text/paths, vector PlayStation/system/D-pad/chrome glyphs, slide trigger fill, and 40/90 ms press feedback; reused in both `PadView` and Home cards.
- Built `PadView` (`AndroidView`) + `PadVisualTracker` + `PlayScreen` + `PlayPanel`: `requestUnbufferedDispatch`, direct zero-alloc path `MotionEvent -> TouchEngine -> PadStateSink (ReportPump) -> BleHidTransport.send`, dirty-rect invalidation, display cutout subtraction, `systemGestureExclusionRects`, keep-screen-on, max refresh rate, Back-opens-panel, volume key bindings (40 ms min hold), touch haptics, and neutral state on rotation, pause, window focus loss / call interruption, `ACTION_CANCEL`, and panel open.
- Implemented `ReportPump` (`THREAD_PRIORITY_URGENT_DISPLAY`), `PadHaptics` (touch click + game rumble), `LinkService` (`connectedDevice` foreground service with "Ngắt kết nối" action), `LinkController`, and `link/ble` (`BleUuids`, `BleGattSchema`, `BleGattCallbackAdapter`, `BleSendPacer`, `BleRadioHelper`, `BleHidTransport`) covering sequential `addService`, long reads from offset, low-latency advertising with scan-response fallback, battery level, rumble output report 3, and all seven Bluetooth lessons (`// lesson 1`..`// lesson 7`).
- Built `ConnectSheet` + `BleConnectPanel` (Bluetooth working with next steps for denied permission, Bluetooth off, no advertiser, pairing instructions, and Lesson 7 coexistence warning; Wi-Fi & USB disabled with "Sắp có") and updated `HomeScreen` (1-col portrait / 2-col landscape live previews + connection row).
- Gotcha: Kotlin 2.4 rejects private companion constants accessed from an `internal inline` function; resolved by passing server/device/char directly into `BleSendPacer.trySend`.
- Verified: `gradle :core:test :app:assembleDebug` passed cleanly with zero warnings (`BleHidTransport.kt` is 325 lines; all other files ≤ 294 lines). Not tested on a physical phone/Windows PC yet (checkpoint step).
