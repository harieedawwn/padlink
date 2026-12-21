use super::*;
use crate::proto::GamepadState;
use crate::session::OutgoingPacket;
use crate::sink::LogSink;
use std::net::IpAddr;

fn addr(last: u8) -> SocketAddr {
    SocketAddr::new(IpAddr::V4(Ipv4Addr::new(192, 168, 1, last)), 47801)
}

fn welcome_of(out: &[OutgoingPacket]) -> (u32, u8, u8) {
    assert_eq!(out.len(), 1);
    match proto::decode(&out[0].bytes).unwrap() {
        Packet::Welcome {
            session,
            slot,
            status,
        } => (session, slot, status),
        other => panic!("expected Welcome, got {other:?}"),
    }
}

#[test]
fn drain_batch_keeps_button_press_from_skipped_packet() {
    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, slot, _) = welcome_of(&mgr.handle_packet(
        addr(10),
        Packet::Hello {
            client_id: 7,
            name: "P".into(),
        },
        t0,
        &mut sink,
    ));
    let press_a = GamepadState {
        buttons: 0x1000,
        lx: 100,
        ..Default::default()
    };
    let release_newest = GamepadState {
        buttons: 0,
        lx: 12000,
        ..Default::default()
    };
    let batch = vec![
        (
            addr(10),
            Packet::State {
                session,
                seq: 1,
                time_ms: 10,
                state: press_a,
            },
        ),
        (
            addr(10),
            Packet::State {
                session,
                seq: 2,
                time_ms: 12,
                state: release_newest,
            },
        ),
    ];
    let replies = mgr.handle_batch(&batch, t0, &mut sink);
    assert_eq!(replies.len(), 1);
    let hist = sink.history.get(&slot).expect("history recorded");
    assert_eq!(hist.len(), 2);
    assert_eq!(hist[0].buttons, 0x1000);
    assert_eq!(hist[0].lx, 12000);
    assert_eq!(hist[1], release_newest);
}

#[test]
fn same_turn_feedback_and_loss_metrics() {
    let mut mgr = SessionManager::new(1);
    let mut sink = LogSink::new(false);
    let t0 = Instant::now();
    let (session, _, _) = welcome_of(&mgr.handle_packet(
        addr(10),
        Packet::Hello {
            client_id: 8,
            name: "P".into(),
        },
        t0,
        &mut sink,
    ));
    let _ = mgr.handle_packet(
        addr(10),
        Packet::State {
            session,
            seq: 1,
            time_ms: 100,
            state: GamepadState::default(),
        },
        t0,
        &mut sink,
    );
    // Jump seq from 1 to 11 (9 lost, 10 expected delta; total expected = 1 + 10 = 11)
    let replies = mgr.handle_packet(
        addr(10),
        Packet::State {
            session,
            seq: 11,
            time_ms: 350,
            state: GamepadState::default(),
        },
        t0 + Duration::from_millis(250),
        &mut sink,
    );
    assert_eq!(replies.len(), 1);
    match proto::decode(&replies[0].bytes).unwrap() {
        Packet::Feedback {
            echo_time_ms,
            loss_permille,
            max_gap_ms,
            ..
        } => {
            assert_eq!(echo_time_ms, 350);
            assert!(loss_permille >= 800, "expected high loss, got {loss_permille}");
            assert!(max_gap_ms >= 250, "expected gap >= 250, got {max_gap_ms}");
        }
        other => panic!("expected Feedback, got {other:?}"),
    }
}

#[test]
fn beacon_stall_200ms_does_not_delay_state_handling() {
    let pc_sock = UdpSocket::bind("127.0.0.1:0").expect("bind pc test socket");
    pc_sock
        .set_read_timeout(Some(Duration::from_millis(20)))
        .unwrap();
    let pc_addr = pc_sock.local_addr().unwrap();

    let client_sock = UdpSocket::bind("127.0.0.1:0").expect("bind client test socket");
    client_sock
        .set_read_timeout(Some(Duration::from_millis(120)))
        .unwrap();

    let snapshot = Arc::new(Mutex::new(SharedSnapshot::default()));
    let retry = Arc::new(AtomicBool::new(false));
    let stop = Arc::new(AtomicBool::new(false));
    let beacon_started = Arc::new(AtomicBool::new(false));

    let hk_stop = Arc::clone(&stop);
    let hk_snap = Arc::clone(&snapshot);
    let hk_retry = Arc::clone(&retry);
    let hk_started = Arc::clone(&beacon_started);
    let hk = thread::spawn(move || {
        run_housekeeping_loop(
            "TestPC".into(),
            pc_addr.port(),
            hk_snap,
            hk_retry,
            hk_stop,
            false,
            move |_active| {
                hk_started.store(true, Ordering::Release);
                thread::sleep(Duration::from_millis(200));
                (Ipv4Addr::LOCALHOST, false)
            },
            || true,
            |_url| {},
            |_on_wifi| {},
        );
    });

    let rx_stop = Arc::clone(&stop);
    let rx_snap = Arc::clone(&snapshot);
    let rx_retry = Arc::clone(&retry);
    let rx = thread::spawn(move || {
        run_receive_loop(
            &pc_sock,
            Box::new(LogSink::new(false)),
            SessionManager::new(1),
            rx_snap,
            rx_retry,
            rx_stop,
            || {},
        );
    });

    // Wait until the 200 ms beacon stall is actively running, then verify STATE->FEEDBACK is fast.
    let wait_start = Instant::now();
    while !beacon_started.load(Ordering::Acquire) {
        assert!(wait_start.elapsed() < Duration::from_secs(1), "beacon never started");
        thread::yield_now();
    }

    let hello = proto::encode_hello(42, "TestPhone");
    client_sock.send_to(&hello, pc_addr).unwrap();
    let mut buf = [0u8; 256];
    let (n, _) = client_sock.recv_from(&mut buf).unwrap();
    let session = match proto::decode(&buf[..n]).unwrap() {
        Packet::Welcome { session, .. } => session,
        other => panic!("expected Welcome, got {other:?}"),
    };

    let t_send = Instant::now();
    let state = proto::encode_state(session, 1, 777, &GamepadState::default());
    client_sock.send_to(&state, pc_addr).unwrap();
    let (n, _) = client_sock.recv_from(&mut buf).unwrap();
    let elapsed = t_send.elapsed();

    stop.store(true, Ordering::Relaxed);
    let _ = rx.join();
    let _ = hk.join();

    match proto::decode(&buf[..n]).unwrap() {
        Packet::Feedback { echo_time_ms, .. } => assert_eq!(echo_time_ms, 777),
        other => panic!("expected Feedback, got {other:?}"),
    }
    assert!(
        elapsed < Duration::from_millis(80),
        "beacon stall delayed STATE->FEEDBACK by {elapsed:?}"
    );
}
