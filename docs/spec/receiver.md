# PadLink PC (Rust, `pc/`, binary `padlink-pc`)

Console program, one portable exe, no installer. Crates: `vigem-client` 0.1.4 (feature `unstable_xtarget_notification`, only for `cfg(windows)`), `if-addrs`, `qrcode` (default-features = false), `socket2`. Release profile: lto, strip, panic=abort, opt-level 3.

- `trait PadSink { plug, update, unplug, rumble }` with `VigemSink` (Windows) and `LogSink` (other systems), so `cargo test` runs anywhere. Example for rumble: the crate's `examples/notification.rs`.
- Virtual pad = Xbox 360 wired, one per slot, up to 4. Its button bits equal ours.
- Files: `main.rs` (wiring), `proto.rs` (packets + golden tests), `session.rs` (slots, seq, timeouts; pure and tested), `net.rs`, `sink.rs`, `screen.rs`.
- Windows: `SetConsoleOutputCP(65001)`, `timeBeginPeriod(1)`, high process priority, disable console QuickEdit (a click must not freeze the program), ignore WSAECONNRESET on UDP receive.
- ViGEmBus missing → explain in Vietnamese, open `https://github.com/nefarius/ViGEmBus/releases/latest` once, retry every 3 s until it appears. Never download or install anything by itself.
- Port in use → say the program is already open, wait for Enter.

Screen (redrawn only on change, plain text, no colours needed):
```
PadLink PC đang chờ điện thoại
Tên máy: DESKTOP-ABC      Địa chỉ: 192.168.1.20

[QR]

Tay cầm 1   Galaxy A54    đã kết nối
Đóng cửa sổ này để ngắt.
```
