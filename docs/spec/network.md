# Wi-Fi and USB: one UDP protocol

USB uses **USB tethering**, which is an IP link over the cable: same code, no developer mode, no ADB. The app opens the system tethering screen (try action `android.settings.TETHER_SETTINGS`, then component `com.android.settings/.TetherSettings`, then wireless settings). Mention that the PC may use the phone's mobile data while tethered.

PC binds UDP **47800**, phone binds UDP **47801**. In Wi-Fi mode (when enabled in Advanced settings), bind a fresh unconnected phone socket to the Wi-Fi `Network` whose subnet contains the PC via `network.bindSocket(socket)`; USB tethering and hotspot stay unbound. Never call `bindProcessToNetwork`.

## Discovery that avoids the Windows Firewall
The PC speaks first: every second it sends BEACON from port 47800 to the directed broadcast address of every IPv4 interface, port 47801. The phone answers by unicast to the source address. Windows normally lets such replies in without a rule. Once linked, the PC keeps sending FEEDBACK, which holds the path open. Fallbacks when no beacon arrives within 4 s: scan the QR code shown by the receiver, or type the IP; the phone then sends HELLO first.
Phone holds a `MulticastLock` while searching and a `WIFI_MODE_FULL_LOW_LATENCY` WifiLock while linked over Wi-Fi.

## Packets (little endian). Header: `50 4C` "PL", version `01`, type
| Type | Dir | Body |
|---|---|---|
| 01 BEACON | PC→phone | pcId u32, nameLen u8, name utf8 (≤32 bytes) |
| 02 HELLO | phone→PC | clientId u32 (random, stored), nameLen u8, name |
| 03 WELCOME | PC→phone | session u32, slot u8 (1..4, 0 if refused), status u8: 0 ok, 1 full, 2 driver missing, 3 driver error |
| 10 STATE | phone→PC | session u32, seq u32, timeMs u32, buttons u16 (XInput bits), lt u8, rt u8, lx ly rx ry i16 (+y up) = 28 bytes total |
| 11 FEEDBACK | PC→phone | session u32, echoTimeMs u32, strong u8, weak u8 [, lossPermille u16, maxGapMs u16] (PC sends 18 bytes; readers accept both 14 and 18) |
| 12 BYE | both | session u32 |
| 13 STATS | PC→phone | session u32, gapsOver30Ms u16, pcScans u16, gapsInScan u16, flags u16 = 16 bytes total (once/s; old peers ignore unknown types) |

Golden STATE: session 0x11223344, seq 1, time 1000, A + D-pad up, LT full, left stick full right, right stick full down:
`50 4C 01 10 44 33 22 11 01 00 00 00 E8 03 00 00 01 10 FF 00 FF 7F 00 00 00 00 01 80`
Golden STATS (`seed/udp_golden_stats.hex`): session 0x11223344, gapsOver30Ms 12, pcScans 3, gapsInScan 2, flags 0x0007:
`50 4C 01 13 44 33 22 11 0C 00 03 00 02 00 07 00`
QR text: `padlink://<ip>:47800` (one per usable interface; the receiver prints the best one, prefers private addresses, skips virtual adapters when possible).

## Phone behaviour
- HELLO every 300 ms until WELCOME; after 3 s without FEEDBACK go back to HELLO with the same clientId.
- STATE through ReportPump: buttons, D-pad, and triggers crossing 0 bypass the 8 ms gap and repeat at +4 ms and +12 ms (new seq). Stick and trigger-slide movement have no repeats and are capped at 125 pkt/s (8 ms gap). Keep-alive on the play screen is 20 ms while a finger is down or within 3 s of the last touch, otherwise 150 ms. Total hard cap: 200 pkt/s.
- Decide Wi-Fi lock by checking whether the PC IPv4 address lies inside a Wi-Fi interface subnet (`allNetworks` + `LinkProperties`), not `activeNetwork`. On API < 34 also hold `WIFI_MODE_FULL_HIGH_PERF` alongside `WIFI_MODE_FULL_LOW_LATENCY`.
- RTT = now - echoTimeMs (ignoring `echoTimeMs == 0`); show median and p95 RTT, pkt/s, and PC-reported loss in the Play panel.
- Default `trafficClass = 0xB8`. One-shot per-session probe: if RTT p95 stays > 40 ms for 5 s, probe `0x80` (CS4) for 5 s and `0` for 5 s, then keep the lowest p95. Reuse one buffer and one DatagramPacket.

## PC behaviour
- Two threads: a `TIME_CRITICAL` receive thread (64 KB socket receive buffer) that only receives, applies and replies; and a housekeeping thread for interface discovery, beacons (1 s), driver retry (3 s), and screen drawing. Stop beacons on any subnet that has an active phone.
- After a blocking receive, drain queued datagrams and coalesce contiguous STATE per session, preserving any button press that appeared only in a skipped packet (apply that press first, then the newest state).
- Validate magic, version and exact length (accepting both 14-byte and 18-byte FEEDBACK); ignore everything else. Accept only private, link-local or CGNAT source addresses (plus loopback for tests).
- Drop STATE whose seq isn't newer (wrapping compare).
- 500 ms without STATE → neutral state. 10 s → unplug the pad but keep the slot for that clientId.
- Emit 18-byte FEEDBACK (with `lossPermille`, `maxGapMs`) within the same loop turn as STATE at least 5 times/s (every 200 ms), and immediately when rumble changes. Periodic/rumble `tick()` packets use `echoTimeMs = 0` so PC hold time never inflates RTT.
- Emit 16-byte STATS (`0x13`) once per second with cumulative counts of gaps > 30 ms, PC WLAN scans, gaps inside a scan, and WLAN status flags. While a phone is linked on Wi-Fi, keep one `WlanOpenHandle` open on the housekeeping thread, set media streaming mode ON and background scan OFF, monitor ACM scan notifications, and restore both on unlink, Ctrl+C, or window close.
