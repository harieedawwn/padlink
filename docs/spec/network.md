# Wi-Fi and USB: one UDP protocol

USB uses **USB tethering**, which is an IP link over the cable: same code, no developer mode, no ADB. The app opens the system tethering screen (try action `android.settings.TETHER_SETTINGS`, then component `com.android.settings/.TetherSettings`, then wireless settings). Mention that the PC may use the phone's mobile data while tethered.

PC binds UDP **47800**, phone binds UDP **47801**. Never bind the phone socket to a specific `Network`: tethering must work too.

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
| 11 FEEDBACK | PC→phone | session u32, echoTimeMs u32, strong u8, weak u8 |
| 12 BYE | both | session u32 |

Golden STATE: session 0x11223344, seq 1, time 1000, A + D-pad up, LT full, left stick full right, right stick full down:
`50 4C 01 10 44 33 22 11 01 00 00 00 E8 03 00 00 01 10 FF 00 FF 7F 00 00 00 00 01 80`
QR text: `padlink://<ip>:47800` (one per usable interface; the receiver prints the best one, prefers private addresses, skips virtual adapters when possible).

## Phone behaviour
- HELLO every 300 ms until WELCOME; after 3 s without FEEDBACK go back to HELLO with the same clientId.
- STATE through ReportPump. After every change, send the same state again 4 ms and 12 ms later (new seq) so a lost packet costs milliseconds, not a stuck key.
- RTT = now - echoTimeMs; show the median of the last 20 plus jitter.
- Set `trafficClass = 0xB8` on the socket. Reuse one buffer and one DatagramPacket.

## PC behaviour
- Validate magic, version and exact length; ignore everything else. Accept only private, link-local or CGNAT source addresses.
- Drop STATE whose seq isn't newer (wrapping compare). Apply immediately on the receive thread; no polling loop.
- 500 ms without STATE → neutral state. 10 s → unplug the pad but keep the slot for that clientId.
- FEEDBACK at once when rumble changes, and every 200 ms.
