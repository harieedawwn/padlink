use crate::session::SlotView;
use qrcode::render::unicode;
use qrcode::QrCode;
use std::io::{self, Write};
use std::net::Ipv4Addr;

pub const VIGEM_RELEASES_URL: &str = "https://github.com/nefarius/ViGEmBus/releases/latest";

pub fn render_screen(
    hostname: &str,
    ip: Ipv4Addr,
    port: u16,
    slots: &[SlotView],
    driver_missing: bool,
) -> String {
    let mut out = String::new();
    out.push_str("PadLink PC đang chờ điện thoại\n");
    out.push_str(&format!("Tên máy: {hostname}      Địa chỉ: {ip}\n\n"));

    if driver_missing {
        out.push_str("Chưa cài đặt driver ViGEmBus.\n");
        out.push_str("Hãy tải và cài bản mới nhất tại:\n");
        out.push_str(&format!("{VIGEM_RELEASES_URL}\n"));
        out.push_str("Chương trình sẽ tự kiểm tra lại mỗi 3 giây.\n\n");
    }

    let qr_payload = format!("padlink://{ip}:{port}");
    if let Ok(code) = QrCode::new(qr_payload.as_bytes()) {
        let rendered = code
            .render::<unicode::Dense1x2>()
            .quiet_zone(true)
            .build();
        out.push_str(&rendered);
        out.push('\n');
    } else {
        out.push_str(&qr_payload);
        out.push('\n');
    }

    out.push('\n');
    for view in slots {
        let state = if view.connected {
            "đã kết nối"
        } else {
            "đang chờ kết nối lại"
        };
        out.push_str(&format!("Tay cầm {}   {}    {}\n", view.slot, view.name, state));
    }
    if !slots.is_empty() {
        out.push('\n');
    }
    out.push_str("Đóng cửa sổ này để ngắt.\n");
    out
}

pub fn render_port_in_use(port: u16) -> String {
    format!(
        "PadLink PC đang được mở ở cửa sổ khác (cổng UDP {port} đang bận).\nNhấn Enter để đóng."
    )
}

pub struct ScreenPrinter {
    last: String,
}

impl ScreenPrinter {
    pub fn new() -> Self {
        Self {
            last: String::new(),
        }
    }

    pub fn update(&mut self, next: String) {
        if next == self.last {
            return;
        }
        let mut stdout = io::stdout().lock();
        // Clear screen and move cursor home using ANSI escape sequence (Windows 10+ VT enabled / safe fallback).
        let _ = write!(stdout, "\x1b[2J\x1b[H{next}");
        let _ = stdout.flush();
        self.last = next;
    }
}
