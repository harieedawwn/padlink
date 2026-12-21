mod net;
mod proto;
mod screen;
mod session;
mod sink;

use net::PC_PORT;
use screen::{render_port_in_use, render_screen, ScreenPrinter, VIGEM_RELEASES_URL};
use session::SessionManager;
use sink::{DriverStatus, LogSink, PadSink};
use std::io::{self, ErrorKind, Read};
use std::time::{Duration, Instant};

const BEACON_INTERVAL: Duration = Duration::from_secs(1);
const DRIVER_RETRY_INTERVAL: Duration = Duration::from_secs(3);

#[cfg(windows)]
mod platform {
    use std::ffi::c_void;
    use std::process::Command;

    const CP_UTF8: u32 = 65001;
    const HIGH_PRIORITY_CLASS: u32 = 0x0000_0080;
    const STD_INPUT_HANDLE: u32 = 0xFFFF_FFF6;
    const STD_OUTPUT_HANDLE: u32 = 0xFFFF_FFF5;
    const ENABLE_QUICK_EDIT_MODE: u32 = 0x0040;
    const ENABLE_EXTENDED_FLAGS: u32 = 0x0080;
    const ENABLE_VIRTUAL_TERMINAL_PROCESSING: u32 = 0x0004;

    #[link(name = "kernel32")]
    extern "system" {
        fn SetConsoleOutputCP(code_page_id: u32) -> i32;
        fn GetCurrentProcess() -> *mut c_void;
        fn SetPriorityClass(h_process: *mut c_void, dw_priority_class: u32) -> i32;
        fn GetStdHandle(n_std_handle: u32) -> *mut c_void;
        fn GetConsoleMode(h_console_handle: *mut c_void, lp_mode: *mut u32) -> i32;
        fn SetConsoleMode(h_console_handle: *mut c_void, dw_mode: u32) -> i32;
    }

    #[link(name = "winmm")]
    extern "system" {
        fn timeBeginPeriod(u_period: u32) -> u32;
    }

    pub fn init_windows_console_and_timer() {
        unsafe {
            let _ = SetConsoleOutputCP(CP_UTF8);
            let _ = timeBeginPeriod(1);
            let _ = SetPriorityClass(GetCurrentProcess(), HIGH_PRIORITY_CLASS);
            let stdin = GetStdHandle(STD_INPUT_HANDLE);
            let mut mode: u32 = 0;
            if GetConsoleMode(stdin, &mut mode) != 0 {
                let updated = (mode & !ENABLE_QUICK_EDIT_MODE) | ENABLE_EXTENDED_FLAGS;
                let _ = SetConsoleMode(stdin, updated);
            }
            let stdout = GetStdHandle(STD_OUTPUT_HANDLE);
            let mut out_mode: u32 = 0;
            if GetConsoleMode(stdout, &mut out_mode) != 0 {
                let _ = SetConsoleMode(stdout, out_mode | ENABLE_VIRTUAL_TERMINAL_PROCESSING);
            }
        }
    }

    pub fn open_url_once(url: &str) {
        let _ = Command::new("cmd")
            .args(["/c", "start", "", url])
            .spawn();
    }
}

#[cfg(not(windows))]
mod platform {
    pub fn init_windows_console_and_timer() {}
    pub fn open_url_once(_url: &str) {}
}

fn parse_args() -> (bool, u16) {
    let mut use_log_sink = false;
    let mut port = PC_PORT;
    let mut args = std::env::args().skip(1);
    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--log" => use_log_sink = true,
            "--port" => {
                if let Some(p) = args.next().and_then(|v| v.parse::<u16>().ok()) {
                    port = p;
                }
            }
            _ => {}
        }
    }
    (use_log_sink, port)
}

fn wait_for_enter() {
    let mut buf = [0u8; 1];
    let _ = io::stdin().read(&mut buf);
}

fn main() {
    platform::init_windows_console_and_timer();
    let (use_log_sink, port) = parse_args();

    let socket = match net::bind_udp(port) {
        Ok(s) => s,
        Err(e) if e.kind() == ErrorKind::AddrInUse => {
            println!("{}", render_port_in_use(port));
            wait_for_enter();
            return;
        }
        Err(e) => {
            eprintln!("Không mở được cổng UDP {port}: {e}");
            wait_for_enter();
            return;
        }
    };

    let mut sink: Box<dyn PadSink> = create_sink(use_log_sink);
    let hostname = net::local_hostname();
    let pc_id = net::generate_pc_id();
    let beacon_bytes = proto::encode_beacon(pc_id, &hostname);
    let mut sessions = SessionManager::new(pc_id);
    let mut printer = ScreenPrinter::new();

    let mut best_ip = std::net::Ipv4Addr::LOCALHOST;
    let mut opened_driver_page = false;

    let mut last_beacon: Option<Instant> = None;
    let mut last_driver_retry = Instant::now();
    let mut last_screen_key: Option<(std::net::Ipv4Addr, bool, Vec<session::SlotView>)> = None;
    let mut recv_buf = [0u8; 256];

    loop {
        let now = Instant::now();

        if sink.driver_status() == DriverStatus::Missing {
            if !opened_driver_page {
                opened_driver_page = true;
                platform::open_url_once(VIGEM_RELEASES_URL);
            }
            if now.saturating_duration_since(last_driver_retry) >= DRIVER_RETRY_INTERVAL {
                last_driver_retry = now;
                sink.retry_driver();
            }
        }

        let beacon_due = last_beacon
            .map(|t| now.saturating_duration_since(t) >= BEACON_INTERVAL)
            .unwrap_or(true);
        if beacon_due {
            last_beacon = Some(now);
            let ifaces = net::discover_interfaces();
            best_ip = net::pick_best_ip(&ifaces);
            net::send_beacons(&socket, &ifaces, &beacon_bytes);
        }

        match socket.recv_from(&mut recv_buf) {
            Ok((len, src)) => {
                if net::is_allowed_source(src.ip()) {
                    if let Some(pkt) = proto::decode(&recv_buf[..len]) {
                        let replies = sessions.handle_packet(src, pkt, Instant::now(), sink.as_mut());
                        for r in replies {
                            let _ = socket.send_to(&r.bytes, r.to);
                        }
                    }
                }
            }
            Err(e) if e.kind() == ErrorKind::WouldBlock || e.kind() == ErrorKind::TimedOut => {}
            Err(e) if net::is_conn_reset(&e) => {}
            Err(_) => {}
        }

        let tick_replies = sessions.tick(Instant::now(), sink.as_mut());
        for r in tick_replies {
            let _ = socket.send_to(&r.bytes, r.to);
        }

        let views = sessions.active_views();
        let driver_missing = sink.driver_status() == DriverStatus::Missing;
        let screen_key = (best_ip, driver_missing, views);
        if last_screen_key.as_ref() != Some(&screen_key) {
            printer.update(render_screen(
                &hostname,
                screen_key.0,
                port,
                &screen_key.2,
                screen_key.1,
            ));
            last_screen_key = Some(screen_key);
        }
    }
}

fn create_sink(use_log_sink: bool) -> Box<dyn PadSink> {
    #[cfg(windows)]
    {
        if use_log_sink {
            return Box::new(LogSink::new(true));
        }
        return Box::new(sink::vigem::VigemSink::new());
    }
    #[cfg(not(windows))]
    {
        let _ = use_log_sink;
        Box::new(LogSink::new(true))
    }
}
