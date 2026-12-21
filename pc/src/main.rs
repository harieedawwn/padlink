mod net;
mod proto;
mod screen;
mod session;
mod sink;
mod slot;
mod stats;
mod worker;

use net::PC_PORT;
use screen::render_port_in_use;
use session::SessionManager;
use sink::{LogSink, PadSink};
use std::io::{self, ErrorKind, Read};
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex};
use std::thread;
use worker::SharedSnapshot;

#[cfg(windows)]
mod platform {
    use std::ffi::c_void;
    use std::process::Command;

    const CP_UTF8: u32 = 65001;
    const HIGH_PRIORITY_CLASS: u32 = 0x0000_0080;
    const THREAD_PRIORITY_TIME_CRITICAL: i32 = 15;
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
        fn GetCurrentThread() -> *mut c_void;
        fn SetThreadPriority(h_thread: *mut c_void, n_priority: i32) -> i32;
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

    pub fn set_current_thread_time_critical() {
        unsafe {
            let _ = SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_TIME_CRITICAL);
        }
    }

    pub fn open_url_once(url: &str) {
        let _ = Command::new("cmd").args(["/c", "start", "", url]).spawn();
    }
}

#[cfg(not(windows))]
mod platform {
    pub fn init_windows_console_and_timer() {}
    pub fn set_current_thread_time_critical() {}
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

    let beacon_socket = match socket.try_clone() {
        Ok(s) => s,
        Err(e) => {
            eprintln!("Không nhân bản được socket UDP: {e}");
            wait_for_enter();
            return;
        }
    };

    let sink: Box<dyn PadSink> = create_sink(use_log_sink);
    let hostname = net::local_hostname();
    let pc_id = net::generate_pc_id();
    let beacon_bytes = proto::encode_beacon(pc_id, &hostname);
    let sessions = SessionManager::new(pc_id);

    let snapshot = Arc::new(Mutex::new(SharedSnapshot::default()));
    let driver_retry_ready = Arc::new(AtomicBool::new(false));
    let stop = Arc::new(AtomicBool::new(false));

    let hk_snapshot = Arc::clone(&snapshot);
    let hk_retry = Arc::clone(&driver_retry_ready);
    let hk_stop = Arc::clone(&stop);
    let hk_hostname = hostname.clone();
    let hk_handle = thread::spawn(move || {
        worker::run_housekeeping_loop(
            hk_hostname,
            port,
            hk_snapshot,
            hk_retry,
            hk_stop,
            true,
            move |active_ips| {
                let ifaces = net::discover_interfaces();
                let best_ip = net::pick_best_ip(&ifaces);
                net::send_beacons_filtered(&beacon_socket, &ifaces, &beacon_bytes, active_ips);
                best_ip
            },
            move || probe_driver(use_log_sink),
            platform::open_url_once,
        );
    });

    worker::run_receive_loop(
        &socket,
        sink,
        sessions,
        snapshot,
        driver_retry_ready,
        stop,
        platform::set_current_thread_time_critical,
    );

    let _ = hk_handle.join();
}

fn probe_driver(use_log_sink: bool) -> bool {
    #[cfg(windows)]
    {
        if use_log_sink {
            return true;
        }
        return sink::vigem::probe_driver_available();
    }
    #[cfg(not(windows))]
    {
        let _ = use_log_sink;
        true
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
