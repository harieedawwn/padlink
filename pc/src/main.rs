mod net;
mod platform;
mod proto;
mod screen;
mod session;
mod sink;
mod slot;
mod stats;
mod wlan;
mod worker;

use net::PC_PORT;
use screen::render_port_in_use;
use session::SessionManager;
use sink::{LogSink, PadSink};
use stats::ScanHistory;
use std::io::{self, ErrorKind, Read};
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex};
use std::thread;
use worker::SharedSnapshot;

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
    // Experimental Windows tuning from P8 is off unless started with --tune.
    let tune = std::env::args().any(|a| a == "--tune");
    platform::init_windows_console_and_timer(tune);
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

    let scan_history = Arc::new(Mutex::new(ScanHistory::default()));
    wlan::init_wlan(Arc::clone(&scan_history));

    let sessions = SessionManager::with_scan_history(pc_id, Arc::clone(&scan_history));
    let snapshot = Arc::new(Mutex::new(SharedSnapshot::default()));
    let driver_retry_ready = Arc::new(AtomicBool::new(false));
    let stop = Arc::new(AtomicBool::new(false));

    platform::install_ctrl_handler(Arc::clone(&stop), wlan::restore_and_close_now);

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
                let on_wifi = net::is_any_client_on_wifi(&ifaces, active_ips);
                net::send_beacons_filtered(&beacon_socket, &ifaces, &beacon_bytes, active_ips);
                (best_ip, on_wifi)
            },
            move || probe_driver(use_log_sink),
            platform::open_url_once,
            move |active| {
                if tune {
                    wlan::sync_for_clients(active);
                }
            },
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
    wlan::restore_and_close_now();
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
