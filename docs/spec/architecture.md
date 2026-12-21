# Architecture

## Toolchain (pinned as one set; checked 2026-12-21, not yet compiled together)
Gradle 9.8.2 · AGP 9.5.1 (built-in Kotlin: do NOT apply `org.jetbrains.kotlin.android`) · Kotlin 2.4.21 for `kotlin.jvm`, `kotlin.plugin.compose`, `kotlin.plugin.serialization` · JDK 17 target · compileSdk 37, **targetSdk 36**, minSdk 29.
Declare all four plugins in the root `build.gradle.kts` with `apply false` so they share one classpath (this lifts AGP's bundled Kotlin to 2.4.21).
targetSdk stays 36 on purpose: targeting 37 makes local-network access a runtime permission.
Libraries: compose-bom 2026.08.00 (ui, foundation, material3), activity-compose 1.13.0, core-ktx 1.17.0, lifecycle 2.11.0 (runtime-compose, service), coroutines 1.11.0, serialization-json 1.12.0; tests: kotlin-test. QR scanning: `com.google.android.gms:play-services-code-scanner` (no camera permission). Nothing else. If a pair is incompatible, change only `libs.versions.toml` and log it.

`applicationId = "app.padlink"`, versionCode from `-PbuildNumber` (default 1), versionName `1.0.<buildNumber>`.
Release build: R8 on, signed with `signing/padlink.keystore` (store/key password `android`, alias `androiddebugkey`). It is a public sideload key so new APKs install over old ones; it is not for a store release.

## Data flow
```
MotionEvent ─> PadView ─> TouchEngine(core) ─> PadState ─> ReportPump ─> PadTransport (BLE | UDP)
volume keys ─> KeyBindings(core) ───────┘                                  └─ rumble ─> Haptics
```

## Core contracts (keep these names)
```kotlin
object Btn { const val UP=0x0001; DOWN=0x0002; LEFT=0x0004; RIGHT=0x0008; MENU=0x0010; VIEW=0x0020
  L3=0x0040; R3=0x0080; LB=0x0100; RB=0x0200; GUIDE=0x0400; A=0x1000; B=0x2000; X=0x4000; Y=0x8000 } // XInput bits
class PadState { var buttons:Int; var lt; rt; lx; ly; rx; ry : Float }   // triggers 0..1, sticks -1..1, +y = UP. Mutable, reused, copyFrom()
interface PadTransport {
  val status: StateFlow<LinkStatus>            // Idle, Waiting, Connecting, Connected(name, rttMs?), Error(reason)
  fun start(); fun stop(); fun send(s: PadState): Boolean   // false = radio busy, pump retries with the newest state
  var onRumble: (strong: Float, weak: Float) -> Unit
}
```
**ReportPump**: one thread at THREAD_PRIORITY_URGENT_DISPLAY. `submit(state)` copies into a slot under a short lock and wakes the thread. Newest state always wins; there is never a queue of old states. A change is sent at once, but not sooner than `minGapMs` after the last send (BLE 8, UDP 4). With no change it repeats the last state every 16 ms on the play screen, and every 500 ms elsewhere. Presses shorter than one gap must still reach the host: keep a "pressed since last send" OR-mask and send that press before its release.

**LinkService**: foreground service, type `connectedDevice`; owns the active transport and pump, survives rotation and backgrounding. Notification has one action: "Ngắt kết nối". When the play screen leaves the foreground, send a neutral state.

**Storage**: `filesDir/layouts.json` and `filesDir/settings.json` through `AtomicFile`, on Dispatchers.IO, debounced 300 ms. Corrupt file → rename to `.bad`, reload presets, tell the user once.

**Screens**: a sealed `Screen` (Home, Play(id), Edit(id), Settings) in one saveable state; no navigation library.

## App package layout
`ui/home · ui/play · ui/editor · ui/connect · ui/settings · ui/theme · ui/common · link (service, pump) · link/ble · link/udp · data · haptics`

## System behaviour
- Full screen everywhere from the first frame: edge to edge, status and navigation bars hidden with transient swipe, `layoutInDisplayCutoutMode = always`; re-apply on focus gain. The splash background matches the app background.
- Orientation: `fullUser` by default so both portrait and landscape work; setting can lock either. `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|density|uiMode"`. On rotation all controls are released.
- Play screen: keep screen on, ask for the highest refresh rate, `systemGestureExclusionRects`, and intercept Back: it opens the pad panel, never exits by accident.
- Edge-to-edge play area subtracts the cutout on the sides so no control sits under a camera hole.
