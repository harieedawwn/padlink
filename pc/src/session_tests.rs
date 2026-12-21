use super::*;
use crate::sink::LogSink;
use std::net::{IpAddr, Ipv4Addr};

fn addr(last: u8) -> SocketAddr {
    SocketAddr::new(IpAddr::V4(Ipv4Addr::new(192, 168, 1, last)), 47801)
}

fn welcome_of(out: &[OutgoingPacket]) -> (u32, u8, u8) {
    assert_eq!(out.len(), 1);
    match proto::decode(&out[0].bytes).unwrap() {
        Packet::Welcome { session, slot, status } => (session, slot, status),
        other => panic!("expected Welcome, got {other:?}"),
    }
}

#[test]
fn hello_assigns_4_slots_and_refuses_5th() {
    let mut mgr = SessionManager::new(100);
    let mut sink = LogSink::new(false);
    let now = Instant::now();
    for i in 1..=4u32 {
        let out = mgr.handle_packet(
            addr(i as u8),
            Packet::Hello { client_id: i, name: format!("Phone {i}") },
            now,
            &mut sink,
        );
        let (_, slot, status) = welcome_of(&out);
        assert_eq!((slot, status), (i as u8, WELCOME_OK));
    }
    let out5 = mgr.handle_packet(
        addr(5),
        Packet::Hello { client_id: 5, name: "Phone 5".into() },
        now,
        &mut sink,
    );
    assert_eq!(welcome_of(&out5), (0, 0, WELCOME_FULL));
}

#[test]
fn driver_missing_replies_status_2() {
    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    sink.driver = Some(DriverStatus::Missing);
    let out = mgr.handle_packet(
        addr(10),
        Packet::Hello { client_id: 1, name: "P".into() },
        Instant::now(),
        &mut sink,
    );
    assert_eq!(welcome_of(&out), (0, 0, WELCOME_DRIVER_MISSING));
    assert!(mgr.active_views().is_empty());
}

#[test]
fn seq_drops_old_and_duplicate_with_wraparound() {
    assert!(is_seq_newer(2, 1));
    assert!(!is_seq_newer(1, 1));
    assert!(!is_seq_newer(1, 2));
    assert!(is_seq_newer(0, u32::MAX));
    assert!(!is_seq_newer(u32::MAX, 0));

    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, slot, _) = welcome_of(&mgr.handle_packet(
        addr(10), Packet::Hello { client_id: 7, name: "P".into() }, t0, &mut sink,
    ));
    let s1 = GamepadState { buttons: 0x1000, ..Default::default() };
    let s2 = GamepadState { buttons: 0x2000, ..Default::default() };
    mgr.handle_packet(addr(10), Packet::State { session, seq: 10, time_ms: 1, state: s1 }, t0, &mut sink);
    mgr.handle_packet(addr(10), Packet::State { session, seq: 9, time_ms: 2, state: s2 }, t0, &mut sink);
    mgr.handle_packet(addr(10), Packet::State { session, seq: 10, time_ms: 3, state: s2 }, t0, &mut sink);
    assert_eq!(sink.states.get(&slot), Some(&s1));
}

#[test]
fn timeout_500ms_neutralizes_and_10s_unplugs_keeping_slot() {
    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, slot, _) = welcome_of(&mgr.handle_packet(
        addr(10), Packet::Hello { client_id: 42, name: "Galaxy".into() }, t0, &mut sink,
    ));
    let pressed = GamepadState { buttons: 0x1000, lt: 255, lx: 30000, ..Default::default() };
    mgr.handle_packet(addr(10), Packet::State { session, seq: 1, time_ms: 100, state: pressed }, t0, &mut sink);
    assert_eq!(sink.states.get(&slot), Some(&pressed));

    mgr.tick(t0 + Duration::from_millis(499), &mut sink);
    assert_eq!(sink.states.get(&slot), Some(&pressed));

    mgr.tick(t0 + Duration::from_millis(500), &mut sink);
    assert_eq!(sink.states.get(&slot), Some(&GamepadState::default()));
    assert_eq!(sink.plugged.get(&slot), Some(&true));

    mgr.tick(t0 + Duration::from_secs(10), &mut sink);
    assert!(!sink.plugged.contains_key(&slot));

    let (_, other_slot, _) = welcome_of(&mgr.handle_packet(
        addr(11), Packet::Hello { client_id: 99, name: "Other".into() }, t0 + Duration::from_secs(11), &mut sink,
    ));
    assert_eq!(other_slot, 2);

    let (_, back_slot, status) = welcome_of(&mgr.handle_packet(
        addr(10), Packet::Hello { client_id: 42, name: "Galaxy".into() }, t0 + Duration::from_secs(12), &mut sink,
    ));
    assert_eq!((back_slot, status), (1, WELCOME_OK));
}

#[test]
fn feedback_sent_on_rumble_change_and_every_200ms() {
    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, slot, _) = welcome_of(&mgr.handle_packet(
        addr(10), Packet::Hello { client_id: 1, name: "P".into() }, t0, &mut sink,
    ));
    let first = mgr.handle_packet(
        addr(10), Packet::State { session, seq: 1, time_ms: 555, state: GamepadState::default() }, t0, &mut sink,
    );
    assert_eq!(first.len(), 1);
    assert_eq!(
        proto::decode(&first[0].bytes),
        Some(Packet::Feedback { session, echo_time_ms: 555, strong: 0, weak: 0, loss_permille: 0, max_gap_ms: 0 })
    );
    assert!(mgr.tick(t0 + Duration::from_millis(50), &mut sink).is_empty());

    sink.set_fake_rumble(slot, 180, 90);
    let imm = mgr.tick(t0 + Duration::from_millis(60), &mut sink);
    assert_eq!(imm.len(), 1);
    assert_eq!(
        proto::decode(&imm[0].bytes),
        Some(Packet::Feedback { session, echo_time_ms: 0, strong: 180, weak: 90, loss_permille: 0, max_gap_ms: 0 })
    );
    assert!(mgr.tick(t0 + Duration::from_millis(250), &mut sink).is_empty());
    let periodic = mgr.tick(t0 + Duration::from_millis(260), &mut sink);
    assert_eq!(periodic.len(), 1);
    assert_eq!(
        proto::decode(&periodic[0].bytes),
        Some(Packet::Feedback { session, echo_time_ms: 0, strong: 180, weak: 90, loss_permille: 0, max_gap_ms: 0 })
    );
}

#[test]
fn bye_frees_slot_and_wrong_ip_is_ignored() {
    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, slot, _) = welcome_of(&mgr.handle_packet(
        addr(10), Packet::Hello { client_id: 1, name: "P".into() }, t0, &mut sink,
    ));
    let pressed = GamepadState { buttons: 0x4000, ..Default::default() };
    mgr.handle_packet(addr(99), Packet::State { session, seq: 1, time_ms: 1, state: pressed }, t0, &mut sink);
    assert_eq!(sink.states.get(&slot), Some(&GamepadState::default()));

    mgr.handle_packet(addr(10), Packet::Bye { session }, t0, &mut sink);
    assert!(!sink.plugged.contains_key(&slot));
    assert!(mgr.active_views().is_empty());
}

#[test]
fn stats_packet_emitted_every_1s_with_gaps_and_scans() {
    let scans = Arc::new(Mutex::new(ScanHistory::default()));
    let mut mgr = SessionManager::with_scan_history(1, Arc::clone(&scans));
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, _, _) = welcome_of(&mgr.handle_packet(
        addr(10), Packet::Hello { client_id: 77, name: "Phone".into() }, t0, &mut sink,
    ));

    // 20 ms cadence, then 60 ms stall during a PC WLAN scan
    let s = GamepadState::default();
    let _ = mgr.handle_packet(addr(10), Packet::State { session, seq: 1, time_ms: 1, state: s }, t0, &mut sink);
    let _ = mgr.handle_packet(
        addr(10), Packet::State { session, seq: 2, time_ms: 21, state: s }, t0 + Duration::from_millis(20), &mut sink,
    );
    let _ = mgr.handle_packet(
        addr(10), Packet::State { session, seq: 3, time_ms: 81, state: s }, t0 + Duration::from_millis(80), &mut sink,
    );
    scans.lock().unwrap().record_explicit_window(t0 + Duration::from_millis(15), t0 + Duration::from_millis(100));
    scans.lock().unwrap().set_wlan_flags(0x0007);

    // Tick at +1000 ms emits STATS (alongside periodic FEEDBACK)
    let out = mgr.tick(t0 + Duration::from_secs(1), &mut sink);
    let stats_pkt = out.iter().find_map(|p| match proto::decode(&p.bytes) {
        Some(pkt @ Packet::Stats { .. }) => Some(pkt),
        _ => None,
    });
    assert_eq!(
        stats_pkt,
        Some(Packet::Stats {
            session,
            gaps_over_30ms: 1,
            pc_scans: 1,
            gaps_in_scan: 1,
            flags: 0x0007,
        })
    );
}
