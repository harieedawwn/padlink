# PadLink: phone as a game controller

Native Android app (Kotlin, Jetpack Compose) that turns a phone into an Xbox-style controller for a PC, over Bluetooth, Wi-Fi LAN or a USB cable. No cloud, no accounts, no ads. UI language: Vietnamese. Owner edits this repo through AI chats, so keep it cheap to read.

## Map
| Path | What |
|---|---|
| `core/` | pure Kotlin/JVM, no Android imports: state, layout model, touch engine, editor engine, encoders, UDP packets/stats. All unit tests live here |
| `app/` | Android UI (`ui/home`, `play`, `editor`, `connect`, `settings`, `theme`, `common`), storage/sharing (`data`), haptics, and transports (`link`, `link/ble`, `link/udp`) |
| `pc/` | Rust receiver for Windows (`padlink-pc`: Wi-Fi and USB UDP, ViGEmBus Xbox 360 wired, LogSink tests, `test_golden.py`) |
| `seed/` | source data: `presets.json`, `themes.json`, `hid_descriptor.hex`, `udp_golden_state.hex`. Copy into resources, never retype |
| `design/` | icon vectors (final), `preview-layouts.png` (target look of the pad) |
| `docs/spec/` | source of truth. Read only the file your phase lists |
| `docs/HOW_TO_EDIT.md` | quick index: "to change X, open file Y" |
| `docs/phases/` | one file per phase: status, scope, done-when, log |
| `docs/archive/` | old notes, superseded. Do not read |
| `.github/workflows/build.yml` | final; builds APK and EXE. Don't change without a reason in the phase log |

## Commands
- Core tests: `gradle :core:test -q` · App compile: `gradle :app:assembleDebug -q` · Receiver: `cd pc && cargo test -q`
- If the Android SDK, Gradle or Maven is unreachable in your sandbox: don't fight it for more than 5 minutes. Run what you can (`kotlinc`, `cargo test`), re-read each new file once for imports, nullability and API signatures, and write "NOT COMPILED" in the phase log. GitHub Actions compiles later.
- Never start an emulator or run the APK. The owner tests on a real phone.

## Rules
1. Files ≤ 300 lines, one purpose each. A new control type, theme or transport = one new file plus one registry line.
2. Every user-visible string in `app/src/main/res/values/strings.xml`, in Vietnamese. No hard-coded colours or sizes outside `ui/theme/`.
3. The input path (touch → state → transport) never touches Compose state, never allocates per event, never waits on disk or the UI thread.
4. All versions live in `gradle/libs.versions.toml`.
5. Dependencies: only those in `docs/spec/architecture.md`. No DI framework, no Room, no navigation library.
6. No gyro/steering, accounts, ads, analytics, macros recorder, external gamepad passthrough, keyboard/mouse mode. These were cut on purpose.
7. No Xbox or PlayStation logos or names as branding. Letter and shape labels on buttons are fine.
8. GPL projects may be read for facts only; copy code only from MIT/Apache sources and list them in `CREDITS.md`.
