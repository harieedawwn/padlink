use super::*;

fn parse_hex(s: &str) -> Vec<u8> {
    s.split_whitespace()
        .map(|tok| u8::from_str_radix(tok, 16).expect("valid hex byte"))
        .collect()
}

#[test]
fn golden_state_matches_shared_file() {
    let expected = parse_hex(include_str!("../../seed/udp_golden_state.hex"));
    let state = GamepadState {
        buttons: 0x1001, // A | UP
        lt: 255,
        rt: 0,
        lx: 32767,
        ly: 0,
        rx: 0,
        ry: -32767,
    };
    let encoded = encode_state(0x1122_3344, 1, 1000, &state);
    assert_eq!(encoded.as_slice(), expected.as_slice());

    let decoded = decode(&expected).expect("golden packet should decode");
    assert_eq!(
        decoded,
        Packet::State {
            session: 0x1122_3344,
            seq: 1,
            time_ms: 1000,
            state,
        }
    );
}

#[test]
fn control_packets_roundtrip() {
    assert_eq!(
        decode(&encode_beacon(42, "My-PC")),
        Some(Packet::Beacon {
            pc_id: 42,
            name: "My-PC".to_string(),
        })
    );
    assert_eq!(
        decode(&encode_hello(99, "Điện thoại")),
        Some(Packet::Hello {
            client_id: 99,
            name: "Điện thoại".to_string(),
        })
    );
    assert_eq!(
        decode(&encode_welcome(7, 2, WELCOME_OK)),
        Some(Packet::Welcome {
            session: 7,
            slot: 2,
            status: WELCOME_OK,
        })
    );
    assert_eq!(
        decode(&encode_feedback_v1(7, 1234, 200, 100)),
        Some(Packet::Feedback {
            session: 7,
            echo_time_ms: 1234,
            strong: 200,
            weak: 100,
            loss_permille: 0,
            max_gap_ms: 0,
        })
    );
    assert_eq!(
        decode(&encode_feedback(7, 1234, 200, 100, 42, 37)),
        Some(Packet::Feedback {
            session: 7,
            echo_time_ms: 1234,
            strong: 200,
            weak: 100,
            loss_permille: 42,
            max_gap_ms: 37,
        })
    );
    assert_eq!(decode(&encode_bye(7)), Some(Packet::Bye { session: 7 }));
}

#[test]
fn feedback_rejects_wrong_lengths() {
    assert_eq!(decode(&encode_feedback_v1(7, 1, 0, 0)[..13]), None);
    let mut bad16 = encode_feedback_v1(7, 1, 0, 0);
    bad16.extend_from_slice(&[0, 0]);
    assert_eq!(decode(&bad16), None);
    let mut bad19 = encode_feedback(7, 1, 0, 0, 0, 0);
    bad19.push(0);
    assert_eq!(decode(&bad19), None);
}

#[test]
fn rejects_invalid_packets() {
    assert_eq!(decode(&[]), None);
    assert_eq!(decode(&[0x00, 0x4C, 0x01, TYPE_BYE, 1, 0, 0, 0]), None);
    assert_eq!(decode(&[0x50, 0x4C, 0x02, TYPE_BYE, 1, 0, 0, 0]), None);
    assert_eq!(decode(&[0x50, 0x4C, 0x01, TYPE_BYE, 1, 0, 0]), None);
    assert_eq!(decode(&[0x50, 0x4C, 0x01, TYPE_STATE, 0, 0, 0, 0]), None);
    assert_eq!(decode(&[0x50, 0x4C, 0x01, 0xFF, 0, 0, 0, 0]), None);
}

#[test]
fn truncates_utf8_on_char_boundary() {
    let long_name = "Tay cầm chơi game điện thoại rất dài";
    let bytes = encode_hello(1, long_name);
    let decoded = decode(&bytes).expect("truncated UTF-8 must stay valid");
    if let Packet::Hello { name, .. } = decoded {
        assert!(name.len() <= MAX_NAME_BYTES);
        assert!(long_name.starts_with(&name));
    } else {
        panic!("expected Hello");
    }
}

#[test]
fn golden_stats_matches_shared_file() {
    let expected = parse_hex(include_str!("../../seed/udp_golden_stats.hex"));
    assert_eq!(expected.len(), STATS_SIZE);
    let encoded = encode_stats(0x1122_3344, 12, 3, 2, 0x0007);
    assert_eq!(encoded.as_slice(), expected.as_slice());

    assert_eq!(
        decode(&expected),
        Some(Packet::Stats {
            session: 0x1122_3344,
            gaps_over_30ms: 12,
            pc_scans: 3,
            gaps_in_scan: 2,
            flags: 0x0007,
        })
    );
    assert_eq!(decode(&expected[..15]), None);
    let mut too_long = expected.clone();
    too_long.push(0);
    assert_eq!(decode(&too_long), None);
}
