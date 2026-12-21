Status: DONE
Model: Gemini 4 Neon · Medium. Architecture and exact encoders; everything later builds on it.
Chat: new
Read: docs/spec/architecture.md, docs/spec/layouts.md, the report table and golden vectors in bluetooth.md, the packet table in network.md

## Do
1. Gradle project: root, `:core`, `:app`, version catalog, R8 rules, signing, manifest with adaptive icon. Icon: `design/ic_launcher_foreground.xml` and `ic_launcher_monochrome.xml` as they are, background colour #15171A.
2. `:core`: PadState and Btn, layout model + JSON reader/writer, unit-to-pixel geometry with anchors, TouchEngine, KeyBindings, stick and trigger curves, HID report encoder, UDP packet codec, ReportPump timing logic with an injected clock.
3. `:app` shell: full screen from the first frame, theme tokens, `Screen` state, storage, presets loaded from seed files (Gradle copies `seed/` into assets; no duplicates in the repo), a plain Home that lists layouts by name.
4. Tests in `:core`: golden vectors (BLE neutral + pressed, STATE packet), touch engine (5 fingers at once, two fingers on one button, rolling A→B, D-pad diagonals and hysteresis, stick clip and dead zone, slide trigger both ways, cancelAll neutral), layout round trip, preset overlap check at four aspect ratios, a short tap between two sends still produces press then release.

## Done when
- [x] `gradle :core:test` passes, or the log says exactly what could not run and why
- [x] every contract in architecture.md exists with the given names
- [x] no Android import in `core/`, no file over 300 lines

## Log
- Created Gradle 9.8.2 + AGP 9.5.1 + Kotlin 2.4.21 project (`settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `:core`, `:app`), R8 rules, release signing, manifest, adaptive icon (`#15171A`), and `seed/` wired directly into `:app` assets and `:core` test resources without duplication.
- Implemented `:core`: `PadState`/`Btn`, `PadTransport`/`LinkStatus`, `LayoutModel`/`LayoutCodec`, `Geometry`, `Curves`, `TouchField`/`TouchEngine`, `KeyBindings`, `HidReportEncoder`, `UdpPacketCodec`, `ReportPumpLogic`.
- Implemented `:app` shell: full-screen edge-to-edge + cutout mode (`shortEdges` on API 29, `always` on API 30+), `ThemeTokens`/`ThemeCatalog`/`PadLinkTheme`, saveable `Screen`, atomic debounced `AppStorage` with `.bad` recovery, and plain `HomeScreen`.
- Verified: `gradle :core:test` (18/18 passed) and `gradle :app:assembleDebug` (BUILD SUCCESSFUL) with JDK 21 and Gradle 9.8.2; all files ≤ 300 lines; zero Android imports in `core/`.
- Not tested: release APK (`assembleRelease`) and on-device run (per rules, owner tests on phone).
