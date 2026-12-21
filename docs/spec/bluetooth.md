# Bluetooth: LE HID over GATT, seen by Windows as an Xbox controller

**Why LE and not `BluetoothHidDevice`:** two open-source projects (Zephyr Pad, Gametap) show that a stock Android phone can publish a HID service from `BluetoothGattServer`. With the Xbox Wireless Controller PnP ID, Windows 10/11 loads its own XInput driver, so nothing is installed on the PC. Gametap measured Samsung phones on classic HID stalling in sniff mode (hundreds of ms); LE has no sniff mode. Don't add a classic mode. Hosts read reports by fixed offsets: never change the descriptor or the layout.

## GATT server (add services one by one, next only after `onServiceAdded`)
| Service | Characteristic | Props | Value |
|---|---|---|---|
| 180A | 2A50 PnP ID | read | `02 5E 04 13 0B 09 05` |
| 180A | 2A29 | read | `PadLink` |
| 180F | 2A19 battery | read, notify | phone battery % |
| 1812 | 2A4A HID info | read (encrypted) | `11 01 00 03` |
| 1812 | 2A4B report map | read (encrypted) | `seed/hid_descriptor.hex`, 283 bytes |
| 1812 | 2A4C control point | write no response (encrypted) | ignored |
| 1812 | 2A4E protocol mode | read, write no response | `01` |
| 1812 | 2A4D input | read, notify (encrypted); descriptors 2902 and 2908=`01 01` | 16 bytes |
| 1812 | 2A4D output | read, write, write no response (encrypted); 2908=`03 02` | rumble |

Long reads: answer from `offset`. Advertise: low latency, high power, connectable, no timeout, service UUID 1812; device name in the scan response (name too long → fall back to no name). Stop advertising while connected.

## Input report 1 (16 bytes, little endian, without the report ID)
| Bytes | Field |
|---|---|
| 0-1, 2-3 | left X, left Y: 0..65535, centre 32768, **up = 0** |
| 4-5, 6-7 | right X, right Y |
| 8-9, 10-11 | LT, RT: 0..1023 |
| 12 | hat: 0 none, 1 up, then clockwise to 8 |
| 13-14 | buttons, bits: A0 B1 X3 Y4 LB6 RB7 VIEW10 MENU11 GUIDE12 L3 13, R3 14 |
| 15 | 0 |

Axis: `floor((v+1)/2*65535 + 0.5)`; Y uses `-y`. Golden tests:
- neutral: `00 80 00 80 00 80 00 80 00 00 00 00 00 00 00 00`
- A + LT full + D-pad up-right + left stick full right: `FF FF 00 80 00 80 00 80 FF 03 00 00 02 01 00 00`

Output report 3 (rumble), 8 bytes: enable mask, left trigger, right trigger, strong, weak (each 0..100), duration ×10 ms, delay, loops. Some hosts prefix the report ID (length 9): accept both.

## Lessons to build in from the start
1. One notification in flight; wait for `onNotificationSent`. Watchdog: after 3 confirmations missing for 100 ms each, stop waiting and pace by time; go back to waiting when one arrives. Without this, one congested moment can silence the pad for good.
2. Windows doesn't re-enable notifications when a bonded PC reconnects. Remember the 2902 value per bonded address; restore it 1 s after connect unless pairing starts. Nothing saved for a bonded host counts as enabled.
3. Send nothing until the link is bonded and encrypted.
4. Android gives a server no way to ask for a short interval. After notifications are on, open a GATT **client** to the same device (`connectGatt(ctx, false, cb, TRANSPORT_LE)`) and call `requestConnectionPriority(HIGH)`. Never open it during pairing. Its failure must not affect the server.
5. Closing the GATT server removes the pad from Windows and stops automatic reconnects. Keep it open while the service lives; "Ngắt kết nối" cancels the connection and stops advertising.
6. Turning Bluetooth off and on: rebuild server and advertising on `STATE_ON`.
7. Phones share one radio for Wi-Fi and Bluetooth. If sends stall over 80 ms several times in 10 s, show once: "Bluetooth đang chập chờn. Tắt Wi-Fi trên điện thoại hoặc chuyển sang mạng 5 GHz."

Permissions: API 31+ BLUETOOTH_CONNECT and BLUETOOTH_ADVERTISE at runtime, asked when the user picks Bluetooth. API 29-30: BLUETOOTH, BLUETOOTH_ADMIN (maxSdkVersion 30).
No advertiser, or `openGattServer`/`addService` fails → Error with "Điện thoại này không phát được tay cầm Bluetooth. Dùng Wi-Fi hoặc cáp USB."

First pairing on Windows: Settings › Bluetooth › Add device › Bluetooth › choose the phone, accept on both sides. If the phone was paired with this PC earlier, remove it on both sides first.
