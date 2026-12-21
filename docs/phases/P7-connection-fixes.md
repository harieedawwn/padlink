Status: TODO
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
- [ ] tests: stick movement gives no repeats and ≤ 125 packets/s; a button change goes out at once with two repeats; the cap holds
- [ ] tests (Rust): draining keeps a press found only in a skipped packet; a 200 ms beacon stall cannot delay STATE handling
- [ ] tests: both FEEDBACK lengths decode in Kotlin and Rust
- [ ] adapter name is restored in every exit path, listed in the Log
- [ ] every item A1 to D has one Log line: done, file, how checked. Nothing is described as "fixed on device"

## Log
