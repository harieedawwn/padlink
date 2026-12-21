# How to edit PadLink

| To change... | Open... |
|---|---|
| Default controller presets (`full`, `race`, `arcade`) | `seed/presets.json` (verified by `core/src/test/kotlin/app/padlink/core/LayoutAndPresetsTest.kt`) |
| Theme accent colours, ABXY colours, or cap styles | `seed/themes.json`, `core/src/main/kotlin/app/padlink/core/CapPalette.kt`, `app/src/main/java/app/padlink/ui/theme/ThemeTokens.kt` |
| Touch feel (rolling, stick curve/dead zone, D-pad hysteresis, slide trigger) | `core/src/main/kotlin/app/padlink/core/TouchEngine.kt` and `Curves.kt` |
| Report rate, short-tap latch, or volume key hold timing | `core/src/main/kotlin/app/padlink/core/ReportPumpLogic.kt`, `KeyBindings.kt`, `app/src/main/java/app/padlink/link/ReportPump.kt` |
| Add a new control template to the Editor "Thêm" grid | `core/src/main/kotlin/app/padlink/core/ControlTemplates.kt` and `app/src/main/java/app/padlink/ui/editor/AddControlSheet.kt` |
| Change how controls look (caps, rims, glyphs, press animation) | `app/src/main/java/app/padlink/ui/common/PadRenderer.kt`, `PadGlyphs.kt`, `app/src/main/java/app/padlink/ui/play/PadVisualTracker.kt` |
| Bluetooth LE HID descriptor, report layout, or reconnection rules | `seed/hid_descriptor.hex`, `core/src/main/kotlin/app/padlink/core/HidReportEncoder.kt`, `app/src/main/java/app/padlink/link/ble/BleHidTransport.kt` and `BleSendPacer.kt` |
| Wi-Fi / USB UDP packet format, discovery, or reconnect | `core/src/main/kotlin/app/padlink/core/UdpPacketCodec.kt`, `app/src/main/java/app/padlink/link/udp/UdpTransport.kt`, `pc/src/proto.rs`, `pc/src/session.rs` |
| PC Windows receiver console UI, ViGEmBus, or timeouts | `pc/src/main.rs`, `pc/src/sink.rs`, `pc/src/screen.rs`, `pc/src/net.rs` |
| Vietnamese UI text, haptics strength, or settings options | `app/src/main/res/values/strings.xml`, `app/src/main/java/app/padlink/haptics/PadHaptics.kt`, `app/src/main/java/app/padlink/ui/settings/SettingsScreen.kt` |

## Rules of thumb
- Keep every `.kt` and `.rs` file ≤ 300 lines.
- Put pure logic and unit tests in `core/` (no Android imports); run `gradle :core:test`.
- Never allocate inside `PadView.onTouchEvent`, `PadRenderer.draw`, `ReportPump`, `BleSendPacer.trySend`, or `UdpSocketIo.sendState`.
- Update `seed/udp_golden_state.hex` if UDP `STATE` wire bytes ever change so Kotlin and Rust golden tests stay locked together.
- Verify Android builds with `gradle :app:assembleDebug :app:assembleRelease` and Windows receiver with `cd pc && cargo test`.
