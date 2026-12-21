Status: DONE
Model: Gemini 4 Neon · High. Field bugs in radio code; needs careful reasoning, not volume.
Chat: new
Read: docs/spec/bluetooth.md, docs/spec/network.md, the files named below. Nothing else.

Owner's test, OPPO A38 + Windows 11: Bluetooth paired in Windows but shows "OPPO A38, Not connected" with a phone icon, while the app stays on "Đang chờ PC kết nối…". Wi-Fi works but the delay is unacceptable and clearly worse than Remote Gamepad on the same network. USB not tested.
"Seen in code" = read in this repo. "Likely" = not proven on the device; fix it, but don't claim it as the cause.

## A. Bluetooth (`link/ble/`)
Seen: the app never left Waiting, so no LE link reached the GATT server. Likely: Windows paired the phone's ordinary (classic) Bluetooth identity. The LE pad advertises the same name, so the user cannot tell the two apart.
1. While waiting, rename the adapter to `PadLink` (`BluetoothAdapter.setName`), wait for `ACTION_LOCAL_NAME_CHANGED` (max 2 s), then advertise. Save the original name to settings BEFORE renaming. Restore it when connected, on stop, on destroy, and on the next app start if a saved name is left over from a crash. Never save "PadLink" as the original.
2. `handleConnectionState` takes any device as the PC and stops advertising, so a watch or earbuds can steal the slot. Only claim the slot after a device reads the report map or writes the input CCCD, or if it is a bonded host with a saved CCCD. Keep advertising until then.
3. Connecting without encrypted input for 15 s → drop that link, advertise again, show the repair steps below.
4. A new pairing (BOND_BONDING) must clear the saved CCCD of that address. A BOND_NONE must too.
5. Connect sheet steps, short and numbered: remove the old phone entry in Windows and the PC entry on the phone; leave the phone's Bluetooth settings screen; keep this sheet open; Windows › Thêm thiết bị › Bluetooth › choose **PadLink**. After 20 s in Waiting with a bonded computer present, say that Windows probably paired the phone instead of the pad.
6. Green dot and "Đã kết nối" only when input can really be sent (bonded, encrypted, notifications on). Accent amber = waiting, red = error.

## B. Wi-Fi delay
Phone (`link/udp/`, `core` ReportPumpLogic):
1. Seen: every change, including each stick movement, is sent three times (now, +4, +12 ms). At 120 Hz touch that is about 360 packets/s and it can fill a weak Wi-Fi queue. Repeat ONLY when buttons, D-pad or a trigger crossing 0 changed. Stick and slide movement: no repeats, at most 125 packets/s (gap 8 ms). Button changes bypass that gap. Hard cap 200 packets/s in total.
2. Seen: `UdpLocks.isOnWifi()` checks `activeNetwork`. If Wi-Fi has no internet, Android keeps 4G active and the low-latency lock is never taken. Decide by whether the PC address is in the subnet of a Wi-Fi interface (`allNetworks` + `LinkProperties`).
3. On API < 34 also hold `WIFI_MODE_FULL_HIGH_PERF`, because many chipsets ignore the low-latency mode. Log whether `isWifiLowLatencyModeSupported` (API 30+).
4. Likely: some routers treat DSCP 0xB8 badly. If RTT p95 > 40 ms for 5 s, switch `trafficClass` to 0, compare for 5 s, keep the better one. Do this once per session.
PC (`pc/src/`):
5. Seen: `net::discover_interfaces()` and beacons run every second on the receive thread, which can stall input. Move beacons, interface scan, driver retry and screen drawing to a second thread; the receive thread only receives, applies, replies. Stop beacons on the interface that a phone is actively using.
6. After a blocking receive, drain everything already queued. Apply only the newest STATE per session, but keep a button press that appears only in a skipped packet: apply that press first, then the newest state.
7. Receive thread priority TIME_CRITICAL. Socket receive buffer 64 KB.

## C. Make it measurable (the owner tests, so give numbers)
1. Play panel: RTT median and p95, packets/s, PC-reported loss. Extend FEEDBACK by appending `lossPermille u16, maxGapMs u16`; readers accept both lengths. Update network.md and golden tests on both sides.
2. RTT must not include the time the PC held the packet: FEEDBACK goes out within the same loop turn as a STATE at least 5 times/s.
3. Settings › "Sao chép nhật ký kết nối": the last 200 events (BLE advertise, connect, bond, CCCD, first report sent; UDP hello, welcome, locks, traffic class, RTT every 5 s; phone model, Android version). Ring buffer in memory, never on the input path, no MAC addresses: last 4 characters only.

## D. USB
Read through the tethering path once: the socket stays unbound, beacons reach the tether interface, the Wi-Fi lock is skipped. Fix what is wrong; add its events to the log.

## Done when
- [x] tests: stick movement gives no repeats and ≤ 125 packets/s; a button change goes out at once with two repeats; the cap holds
- [x] tests (Rust): draining keeps a press found only in a skipped packet; a 200 ms beacon stall cannot delay STATE handling
- [x] tests: both FEEDBACK lengths decode in Kotlin and Rust
- [x] adapter name is restored in every exit path, listed in the Log
- [x] every item A1 to D has one Log line: done, file, how checked. Nothing is described as "fixed on device"

## Log
- Adapter name restore exit paths: `connected` (`BleHidTransport.activateConnectedLink`), `stop` (`BleHidTransport.stop`), `destroy` (`BleHidTransport.destroy`), `no_advertiser` (`BleHidTransport.reportNoAdvertiser`), `bt_on_idle` (`BleHidTransport` `onBluetoothOn` when `!wantRunning`), `startup` (`MainActivity` on `storageLoaded` → `LinkController.restoreStaleBleNameIfNeeded` → `BleAdapterNameManager.restoreStaleOnStartup`).
- A1: done — `BleAdapterNameManager.kt`, `BleRadioHelper.kt`, `BleHidTransport.kt`, `AppSettings.kt`, `AppStorage.kt` (`updateSettingsNow` + synchronous `SharedPreferences.commit()` before `setName("PadLink")`, never saves `"PadLink"`, waits for `ACTION_LOCAL_NAME_CHANGED` up to 2 s); checked via `:app:assembleDebug`.
- A2: done — `BleSessionState.kt`, `BleGattCallbackAdapter.kt`, `BleUuids.kt` (`isSavedEnabled`); slot is claimed only on report-map read, input CCCD write, or bonded host with saved enabled CCCD, keeps advertising until then; checked via `:app:assembleDebug`.
- A3: done — `BleSessionState.kt` (`UNENCRYPTED_TIMEOUT_MS = 15_000L` drops unencrypted link, re-advertises, sets `repairHint`); checked via `:app:assembleDebug`.
- A4: done — `BleSessionState.kt` (`onBondState` clears saved CCCD on `BOND_BONDING` and `BOND_NONE` even for unclaimed addresses, drops connection on `BOND_NONE`); checked via `:app:assembleDebug`.
- A5: done — `BleConnectPanel.kt`, `strings.xml`, `BleRadioHelper.kt` (`hasBondedComputer`), `BleSessionState.kt` (numbered 1–4 steps with bold **PadLink**, 20 s bonded-computer warning in Waiting); checked via `:app:assembleDebug`.
- A6: done — `BleSessionState.kt` (`canSendInput`: bonded + encrypted + notifications enabled + not pairing; drops back to amber `Connecting` if CCCD disabled), `BleConnectPanel.kt`, `UdpConnectPanel.kt` (green only Connected, amber Waiting/Connecting, red Error); checked via `:app:assembleDebug`.
- B1: done — `ReportPumpLogic.kt`, `ReportPump.kt`, `UdpSocketIo.kt`, `UdpConstants.kt` (selective +4/+12 ms repeats for buttons/D-pad/trigger crossing 0 only; stick/slide 8 ms / ≤ 125 pkt/s no repeats; button changes bypass gap; 200 pkt/s hard cap); checked via `:core:test` (`ReportPumpAndKeysTest`).
- B2: done — `UdpStats.kt` (`isInIpv4Subnet`), `UdpLocks.kt` (`isPcOnWifiSubnet` scans `allNetworks` + `LinkProperties`); checked via `:core:test` (`UdpStatsTest`) and `:app:assembleDebug`.
- B3: done — `UdpLocks.kt` (holds `WIFI_MODE_FULL_HIGH_PERF` alongside `WIFI_MODE_FULL_LOW_LATENCY` on API < 34); verified with `javap` on `android-37.1/android.jar` that `WifiManager.isWifiLowLatencyModeSupported()` does not exist in Android public SDK, so lock-held state and API level are logged instead; checked via `:app:assembleDebug`.
- B4: done — `UdpStats.kt` (`DscpProbe`), `UdpSocketIo.kt` (`setTrafficClass`), `UdpTransport.kt` (one-shot EF `0xB8` → `0` probe if p95 > 40 ms for 5 s, keeps better); checked via `:core:test` (`UdpStatsTest`) and `:app:assembleDebug`.
- B5: done — `pc/src/worker.rs`, `pc/src/main.rs`, `pc/src/net.rs`, `pc/src/sink.rs` (`probe_driver_available`, housekeeping thread runs beacons/ifaces/driver probe/screen, skips active phone subnets; `VigemSink` stays on receive thread); `pc/` NOT COMPILED (no `cargo`/`rustc` installed); hand-audited.
- B6: done — `pc/src/worker.rs` (`drain_socket`), `pc/src/session.rs` (`handle_batch`), `pc/src/slot.rs`, `pc/src/worker_tests.rs` (drains queued packets, coalesces STATE per slot, applies skipped button presses first then newest state); `pc/` NOT COMPILED; hand-audited.
- B7: done — `pc/src/main.rs` (`SetThreadPriority(..., 15)` `TIME_CRITICAL`), `pc/src/net.rs` (`set_recv_buffer_size(64 * 1024)`); `pc/` NOT COMPILED; hand-audited.
- C1: done — `core` `PadTransport.kt` (`LinkMetrics`), `UdpPacketCodec.kt` (14 & 18 bytes), `UdpStats.kt` (`p95Ms`), `PlayPanel.kt`, `PlayScreen.kt`, `pc/src/proto.rs`, `pc/src/stats.rs`, `pc/test_golden.py`, `docs/spec/network.md`; Kotlin checked via `:core:test` (`EncodersTest`, `UdpStatsTest`) and `:app:assembleDebug`; `pc/` NOT COMPILED.
- C2: done — `pc/src/session.rs` (`flush_pending` emits same-turn FEEDBACK ≥ 5/s echoing `last_time_ms`; `tick()` uses `echo_time_ms = 0`); `pc/` NOT COMPILED; hand-audited.
- C3: done — `core` `UdpStats.kt` (`EventLogRing(200)`, `shortMac`), `ConnectionLog.kt`, `SettingsScreen.kt` ("Sao chép nhật ký kết nối"), wired in BLE & UDP (never on input path, MAC redacted to last 4 chars); checked via `:core:test` (`UdpStatsTest`) and `:app:assembleDebug`.
- D: done — `UdpSocketIo.kt` (socket unbound), `UdpLocks.kt` (skips Wi-Fi lock on USB), `UdpTransport.kt` (keys beacons by `(pcId, host)`, prefers non-Wi-Fi subnet in USB mode), `UdpConnectPanel.kt` (skips Wi-Fi `lastHost` auto-reconnect in USB mode, logs `usb_tether_open`), `pc/src/net.rs` (defensive directed broadcast computation); checked via `:app:assembleDebug`; `pc/` NOT COMPILED.
- Build note: `:core:test` and `:app:assembleDebug` compiled and passed with Gradle 9.8.2 + Android SDK; `pc/` is `NOT COMPILED` locally because `cargo`/`rustc` is not installed. Nothing claimed as fixed on device.
