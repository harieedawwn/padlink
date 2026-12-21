use crate::net;
use crate::proto::{self, Packet};
use crate::screen::{render_screen, ScreenPrinter, VIGEM_RELEASES_URL};
use crate::session::{SessionManager, SlotView};
use crate::sink::{DriverStatus, PadSink};
use std::io::ErrorKind;
use std::net::{Ipv4Addr, SocketAddr, UdpSocket};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

pub const BEACON_INTERVAL: Duration = Duration::from_secs(1);
pub const DRIVER_RETRY_INTERVAL: Duration = Duration::from_secs(3);
const HOUSEKEEPING_POLL: Duration = Duration::from_millis(50);
const MAX_DRAIN_PER_TURN: usize = 256;

#[derive(Clone, Eq, PartialEq)]
pub struct SharedSnapshot {
    pub views: Vec<SlotView>,
    pub active_ips: Vec<Ipv4Addr>,
    pub driver_status: DriverStatus,
}

impl Default for SharedSnapshot {
    fn default() -> Self {
        Self {
            views: Vec::new(),
            active_ips: Vec::new(),
            driver_status: DriverStatus::Ready,
        }
    }
}

pub fn drain_socket(
    sock: &UdpSocket,
    buf: &mut [u8; 256],
    batch: &mut Vec<(SocketAddr, Packet)>,
) {
    batch.clear();
    match sock.recv_from(buf) {
        Ok((len, src)) => {
            if net::is_allowed_source(src.ip()) {
                if let Some(pkt) = proto::decode(&buf[..len]) {
                    batch.push((src, pkt));
                }
            }
        }
        Err(e) if e.kind() == ErrorKind::WouldBlock || e.kind() == ErrorKind::TimedOut => return,
        Err(e) if net::is_conn_reset(&e) => return,
        Err(_) => return,
    }

    if sock.set_nonblocking(true).is_ok() {
        for _ in 0..MAX_DRAIN_PER_TURN {
            match sock.recv_from(buf) {
                Ok((len, src)) => {
                    if net::is_allowed_source(src.ip()) {
                        if let Some(pkt) = proto::decode(&buf[..len]) {
                            batch.push((src, pkt));
                        }
                    }
                }
                Err(e) if e.kind() == ErrorKind::WouldBlock || e.kind() == ErrorKind::TimedOut => {
                    break;
                }
                Err(e) if net::is_conn_reset(&e) => continue,
                Err(_) => break,
            }
        }
        let _ = sock.set_nonblocking(false);
    }
}

pub fn run_receive_loop(
    socket: &UdpSocket,
    mut sink: Box<dyn PadSink>,
    mut sessions: SessionManager,
    snapshot: Arc<Mutex<SharedSnapshot>>,
    driver_retry_ready: Arc<AtomicBool>,
    stop: Arc<AtomicBool>,
    set_thread_priority: fn(),
) {
    set_thread_priority();
    let mut recv_buf = [0u8; 256];
    let mut batch: Vec<(SocketAddr, Packet)> = Vec::with_capacity(64);
    let initial = SharedSnapshot {
        views: sessions.active_views(),
        active_ips: sessions.active_client_ips(),
        driver_status: sink.driver_status(),
    };
    if let Ok(mut guard) = snapshot.lock() {
        *guard = initial.clone();
    }
    let mut last_snapshot = Some(initial);

    while !stop.load(Ordering::Relaxed) {
        if driver_retry_ready.swap(false, Ordering::AcqRel) {
            sink.retry_driver();
        }

        drain_socket(socket, &mut recv_buf, &mut batch);
        let now = Instant::now();
        if !batch.is_empty() {
            let replies = sessions.handle_batch(&batch, now, sink.as_mut());
            for r in replies {
                let _ = socket.send_to(&r.bytes, r.to);
            }
        }

        let tick_replies = sessions.tick(now, sink.as_mut());
        for r in tick_replies {
            let _ = socket.send_to(&r.bytes, r.to);
        }

        let current = SharedSnapshot {
            views: sessions.active_views(),
            active_ips: sessions.active_client_ips(),
            driver_status: sink.driver_status(),
        };
        if last_snapshot.as_ref() != Some(&current) {
            if let Ok(mut guard) = snapshot.lock() {
                *guard = current.clone();
            }
            last_snapshot = Some(current);
        }
    }
}

#[allow(clippy::too_many_arguments)]
pub fn run_housekeeping_loop<F, P, U, W>(
    hostname: String,
    port: u16,
    snapshot: Arc<Mutex<SharedSnapshot>>,
    driver_retry_ready: Arc<AtomicBool>,
    stop: Arc<AtomicBool>,
    draw_screen: bool,
    mut beacon_step: F,
    mut probe_driver: P,
    mut open_driver_url: U,
    mut wlan_step: W,
) where
    F: FnMut(&[Ipv4Addr]) -> (Ipv4Addr, bool),
    P: FnMut() -> bool,
    U: FnMut(&str),
    W: FnMut(bool),
{
    let mut printer = ScreenPrinter::new();
    let mut best_ip = Ipv4Addr::LOCALHOST;
    let mut opened_driver_page = false;
    let mut last_beacon: Option<Instant> = None;
    let mut last_driver_retry = Instant::now();
    let mut last_screen_key: Option<(Ipv4Addr, bool, Vec<SlotView>)> = None;
    let mut last_wlan_active = false;
    let mut prev_had_clients = false;

    while !stop.load(Ordering::Relaxed) {
        let now = Instant::now();
        let snap = snapshot.lock().map(|g| g.clone()).unwrap_or_default();

        if snap.driver_status == DriverStatus::Missing {
            if !opened_driver_page {
                opened_driver_page = true;
                open_driver_url(VIGEM_RELEASES_URL);
            }
            if now.saturating_duration_since(last_driver_retry) >= DRIVER_RETRY_INTERVAL {
                last_driver_retry = now;
                if probe_driver() {
                    driver_retry_ready.store(true, Ordering::Release);
                }
            }
        }

        let has_clients = !snap.active_ips.is_empty();
        let clients_toggled = has_clients != prev_had_clients;
        prev_had_clients = has_clients;
        let beacon_due = clients_toggled
            || last_beacon
                .map(|t| now.saturating_duration_since(t) >= BEACON_INTERVAL)
                .unwrap_or(true);
        if beacon_due {
            last_beacon = Some(now);
            let (ip, on_wifi) = beacon_step(&snap.active_ips);
            best_ip = ip;
            let wlan_active = has_clients && on_wifi;
            if wlan_active != last_wlan_active {
                wlan_step(wlan_active);
                last_wlan_active = wlan_active;
            }
        }

        if draw_screen {
            let driver_missing = snap.driver_status == DriverStatus::Missing;
            let screen_key = (best_ip, driver_missing, snap.views);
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

        thread::sleep(HOUSEKEEPING_POLL);
    }

    if last_wlan_active {
        wlan_step(false);
    }
}

#[cfg(test)]
#[path = "worker_tests.rs"]
mod tests;
