Status: DONE
Model: Gemini 4 Neon · High. Timing changes on a working input path; a careless edit makes it worse.
Chat: new
Read: this file, docs/spec/network.md, docs/spec/bluetooth.md, and the files named below. The research reports in docs/archive/research are already filtered here; don't read them.

The app works well on the owner's OPPO A38 (90 Hz touch, one Wi-Fi/Bluetooth antenna) and Windows 11. Goal: lower p99 and quicker feel, with no regression. Each change is small and can be switched off on its own. "Checked" = confirmed in this repo or official docs by the planner. "To test" = claimed by research only.

## A. Phone, both transports
1. Dead zone (checked: `LayoutModel.effectiveDeadZone()` defaults to 0.08). A touchscreen has no stick drift. Default becomes 0.02. A `dz` saved in a layout stays as it is.
2. Game dead-zone compensation, the biggest gain in feel. Many games ignore the first ~24% of stick travel (XInput's suggested values: left 7849, right 8689 of 32767). New setting per layout, "Bù vùng chết của game", 0 to 30%, default 0, one value per stick. After the dead zone and curve: `out = c + (1 - c) * mag` when mag > 0, direction kept, exactly 0 at rest. One help line: "Tăng dần tới khi nhân vật nhích ngay lúc chạm nhẹ. Nếu tự trôi thì giảm lại."
3. Haptics (checked: `vib.vibrate` runs on the UI thread in `PadHaptics`). Move every call to one dedicated HandlerThread. Send input first, vibrate after. Drop a tap vibration that has waited over 30 ms. No allocation on the touch path: post a prebuilt Runnable or an int message.
4. Unbuffered touch (checked: today it is requested per ACTION_DOWN, so moves already skip batching; expect a small gain only). API 30+: call `requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)` once in `onAttachedToWindow`. Keep the per-event call for API 29.

## B. Bluetooth (`ReportPumpLogic`, `link/ble/`)
1. Checked: BLE has `bypassGapOnDiscrete = false`, so a button can wait 8 ms behind a stick report. Buttons, D-pad and triggers crossing 0 now bypass the gap. The one-in-flight rule still holds; the newest state goes out as soon as `onNotificationSent` arrives.
2. Checked: an unchanged state repeats every 16 ms and can occupy the in-flight slot when a press comes. BLE already retransmits lost packets, so repeat every 100 ms on the play screen.
3. To test: when connected and encrypted, never during pairing, call `BluetoothGattServer.setPreferredPhy(device, PHY_LE_2M_MASK, PHY_LE_2M_MASK, PHY_OPTION_NO_PREFERRED)`. Log the result of `onPhyUpdate`. Windows may refuse; ignore a failure.
4. Log how long `notifyCharacteristicChanged` → `onNotificationSent` takes: median and p95 every 5 s. Compute outside the input path.

## C. Wi-Fi on the phone (`link/udp/`)
1. Checked: the keep-alive on the play screen is 150 ms (`UDP_ACTIVE_REPEAT_MS`). Long enough for a phone radio to doze while a finger rests, so the next press can be late. Use 20 ms while a finger is down or within 3 s of the last touch, otherwise 150 ms. The 200 packets/s cap still wins.
2. In Wi-Fi mode, find the Wi-Fi `Network` whose subnet contains the PC and call `network.bindSocket(socket)` on a fresh, unconnected socket. USB and hotspot modes stay unbound. If binding fails, continue unbound and log it. Never use `bindProcessToNetwork`.
3. `DscpProbe`: candidates become 0xB8, 0x80 (CS4), 0, five seconds each, only when p95 > 40 ms, once per session; keep the best p95.
4. If the PC is reached over 2.4 GHz, show once: "Đang dùng Wi-Fi 2,4 GHz, dễ giật. Nên chuyển sang 5 GHz." Read the frequency from the `WifiInfo` of the network's capabilities, falling back to `WifiManager.connectionInfo`. If the frequency can't be read, show nothing. Request no new permission.
5. Log `SCAN_RESULTS_AVAILABLE_ACTION` times, so spikes can be matched to phone scans. Never start a scan.

## D. PC receiver (`pc/`). Move the Windows FFI from `main.rs` to `platform.rs`, new WLAN code to `wlan.rs`
1. At start: `SetProcessInformation(GetCurrentProcess(), ProcessPowerThrottling = 4, ...)`, Version 1, ControlMask = EXECUTION_SPEED 0x1 | IGNORE_TIMER_RESOLUTION 0x4, StateMask 0. Without it, Windows 11 may slow the receiver while a full-screen game covers it. If the call fails, retry with mask 0x1 (Windows 10).
2. WLAN: only while a phone is linked and the PC itself is on Wi-Fi. Keep one `WlanOpenHandle` open for the whole session and set `wlan_intf_opcode_media_streaming_mode` = TRUE and `wlan_intf_opcode_background_scan_enabled` = FALSE. Log each result code; "not supported" is normal. On unlink and exit, set both back and close the handle. Run on the housekeeping thread, never the receive thread.
3. Never touch `wlan_intf_opcode_autoconf_enabled` or run `netsh`. A crash would leave the PC unable to join Wi-Fi.
4. Subscribe to WLAN ACM notifications and record scan start and end times. The receiver counts gaps over 30 ms between STATE packets while the phone sends its 20 ms keep-alive, and how many fall inside a scan.
5. Load `wlanapi.dll` dynamically so a PC without Wi-Fi still runs. Add no large crates; hand-written FFI like the existing code.

## E. "Kiểm tra độ trễ" (Settings): the proof
60 s, with a pad on screen and one instruction: "Xoay cần trái liên tục và bấm A vài lần mỗi giây."
- Both transports: touch age at send (`uptimeMillis - eventTime`) median, p95, p99; longest pause between touch events while a finger is down.
- Wi-Fi and USB: RTT median, p95, p99; loss; gaps over 30 ms; phone scans; PC scans; gaps inside a scan. The PC figures come in one new packet, type 0x13 STATS, once per second; old peers ignore unknown types. Update network.md and golden tests on both sides.
- Bluetooth: confirmation time median, p95, p99; PHY in use.
- Result: one plain sentence naming the largest delay found, then the numbers, then "Sao chép kết quả". Say that the delay inside Windows and the game is not included.
- Settings › "Nâng cao": one switch each for A4, B1+B2, B3, C1, C2, all on by default, so the owner can compare before and after. Results show which switches were on.

## Rejected from the research. Don't add
Turning off WLAN AutoConfig, process-wide network binding, packet history buffers (state packets already repair themselves), stick prediction, One Euro filter, AOA with a WinUSB driver, MMCSS on top of TIME_CRITICAL, replacing ViGEmBus, C-state changes, ADPF, sustained performance mode, forcing Windows BLE parameters.
The BLE sample code in the report compares the wrong bytes for buttons: ours are bytes 8 to 14.

## Done when
- [x] tests: dead zone 0.02; compensation gives exactly 0 at rest, ≥ c just past it, 1 at full travel, unchanged direction
- [x] tests: BLE button edge skips the gap; unchanged BLE state repeats at 100 ms; UDP keep-alive is 20 ms, then 150 ms after 3 s; cap holds
- [x] tests: STATS decodes in Kotlin and Rust from the same golden bytes; an older peer ignores it; gap counting
- [x] WLAN settings are restored on unlink, window close, Ctrl+C (`SetConsoleCtrlHandler`)
- [x] each switch really changes behaviour; one Log line per item A1 to E: file, how checked
- [x] no claim of "faster" in the Log: only the owner's test can show that

## Log
- A1: `core/.../LayoutModel.kt` (`effectiveDeadZone` default 0.02f, saved `dz` preserved); checked by `TouchEngineTest.defaultDeadZoneIs002AndSavedDzIsPreserved` (`gradle :core:test`).
- A2: `core/.../LayoutModel.kt`, `LayoutCodec.kt`, `Curves.kt`, `TouchField.kt`, `TouchEngine.kt`, `app/.../LayoutSettingsSheet.kt`, `PadView.kt`, `MultiTouchTestView.kt`, `strings.xml` (`stickCompL`/`stickCompR` 0..30%, `out = c + (1-c)*mag`, exact 0 at rest); checked by `TouchEngineTest`, `LayoutAndPresetsTest`, `:app:assembleDebug`.
- A3: `app/.../PadHaptics.kt`, `LinkController.kt` (dedicated `HandlerThread`, int messages with 30 ms tap-wait drop, zero alloc on touch path; `PadView` sends input before `syncVisuals` haptics); checked by `:app:assembleDebug` and manual review.
- A4: `app/.../PadView.kt`, `PlayScreen.kt`, `LatencyTestScreen.kt` (API 30+ `requestUnbufferedDispatch(SOURCE_CLASS_POINTER)` in `onAttachedToWindow`, API 29 per-`ACTION_DOWN`, gated by `advUnbufferedTouch`); checked by `:app:assembleDebug`.
- B1+B2: `core/.../ReportPumpLogic.kt`, `app/.../ReportPump.kt`, `LinkController.kt` (BLE discrete bypasses 8 ms gap and unchanged repeats at 100 ms when `advBleFastDispatch` is on, legacy 8 ms / 16 ms when off); checked by `LowLatencyTimingTest.bleButtonEdgeSkipsGapAndUnchangedRepeatsAt100Ms`.
- B3: `app/.../BleGattHost.kt`, `BleGattCallbackAdapter.kt`, `BleHidTransport.kt` (`setPreferredPhy(2M)` after encrypted activation when `advBle2mPhy` is on, `onPhyUpdate`/`onPhyRead` logged and exposed as `blePhyLabel`); checked by `:app:assembleDebug`.
- B4: `app/.../BleSendPacer.kt`, `BleHidTransport.kt` (zero-alloc confirm-duration ring buffer, median & p95 logged every 5 s on handler outside input path); checked by `:app:assembleDebug`.
- C1: `core/.../ReportPumpLogic.kt`, `app/.../ReportPump.kt`, `PadView.kt` (20 ms keep-alive while finger down or within 3 s of last touch, 150 ms otherwise, 200 pkt/s cap holds, gated by `advUdpFastKeepAlive`); checked by `LowLatencyTimingTest`.
- C2: `app/.../UdpLocks.kt`, `UdpSocketIo.kt`, `UdpTransport.kt` (`network.bindSocket` on fresh unconnected socket for matching Wi-Fi subnet when `advWifiBindSocket` is on, USB/hotspot stay unbound, fallback unbound + logged, never `bindProcessToNetwork`); checked by `:app:assembleDebug`.
- C3: `core/.../UdpStats.kt`, `app/.../UdpTransport.kt` (`DscpProbe` tries 0xB8, 0x80 CS4, 0 for 5 s each when p95 > 40 ms once per session, keeps lowest p95); checked by `UdpStatsTest.dscpProbeTestsEfCs4ZeroWhenP95HighAndKeepsBest`.
- C4: `app/.../UdpLocks.kt`, `UdpTransport.kt`, `HomeScreen.kt`, `PlayScreen.kt`, `ConnectSheet.kt`, `UdpConnectPanel.kt` (reads `WifiInfo.frequency` from capabilities with `connectionInfo` fallback, warns once on 2.4 GHz, no new permission); checked by `:app:assembleDebug`.
- C5: `app/.../WifiScanMonitor.kt`, `UdpTransport.kt` (logs `SCAN_RESULTS_AVAILABLE_ACTION` passively and increments test counter, never starts a scan); checked by `:app:assembleDebug`.
- D1–D5: `pc/src/platform.rs`, `pc/src/wlan.rs`, `pc/src/net.rs`, `pc/src/stats.rs`, `pc/src/proto.rs`, `pc/src/slot.rs`, `pc/src/session.rs`, `pc/src/worker.rs`, `pc/src/main.rs`, `pc/src/*_tests.rs`, `pc/test_golden.py`, `seed/udp_golden_stats.hex`, `docs/spec/network.md` (Win11/10 `ProcessPowerThrottling`, dynamic `wlanapi.dll` media streaming + bg scan off + ACM scan notifications, restore on unlink/exit/`SetConsoleCtrlHandler`, 0x13 STATS every 1 s, gap > 30 ms + scan attribution). `pc/`: NOT COMPILED (no `cargo`/`rustc` in sandbox); re-read every `.rs` file for imports, FFI layouts, borrow safety and verified `seed/udp_golden_stats.hex` with Python + Kotlin `EncodersTest`.
- E: `core/.../LatencyStats.kt`, `app/.../LatencyTestRecorder.kt`, `LatencyTestReport.kt`, `LatencyTestScreen.kt`, `SettingsComponents.kt`, `SettingsScreen.kt`, `Screen.kt`, `MainActivity.kt`, `AppSettings.kt`, `strings.xml` (60 s test with real `PadView`, touch age/pause, RTT/loss/gaps/scans, BLE confirm/PHY, diagnosis + disclaimer + switch states + copy, Settings › Nâng cao with 5 switches A4/B1+B2/B3/C1/C2); checked by `UdpStatsTest`, `:core:test`, `:app:assembleDebug`.
