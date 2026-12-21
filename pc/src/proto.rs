//! Little-endian UDP packet codec matching `docs/spec/network.md`.
//! Header: `50 4C` ("PL"), version `01`, type u8.

pub const MAGIC: [u8; 2] = [0x50, 0x4C];
pub const VERSION: u8 = 0x01;

pub const TYPE_BEACON: u8 = 0x01;
pub const TYPE_HELLO: u8 = 0x02;
pub const TYPE_WELCOME: u8 = 0x03;
pub const TYPE_STATE: u8 = 0x10;
pub const TYPE_FEEDBACK: u8 = 0x11;
pub const TYPE_BYE: u8 = 0x12;
pub const TYPE_STATS: u8 = 0x13;

pub const STATE_SIZE: usize = 28;
pub const WELCOME_SIZE: usize = 10;
pub const FEEDBACK_SIZE_V1: usize = 14;
pub const FEEDBACK_SIZE: usize = 18;
pub const BYE_SIZE: usize = 8;
pub const STATS_SIZE: usize = 16;
pub const MAX_NAME_BYTES: usize = 32;

pub const WELCOME_OK: u8 = 0;
pub const WELCOME_FULL: u8 = 1;
pub const WELCOME_DRIVER_MISSING: u8 = 2;
pub const WELCOME_DRIVER_ERROR: u8 = 3;

#[derive(Copy, Clone, Debug, Default, Eq, PartialEq)]
pub struct GamepadState {
    pub buttons: u16,
    pub lt: u8,
    pub rt: u8,
    pub lx: i16,
    pub ly: i16,
    pub rx: i16,
    pub ry: i16,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum Packet {
    Beacon { pc_id: u32, name: String },
    Hello { client_id: u32, name: String },
    Welcome { session: u32, slot: u8, status: u8 },
    State { session: u32, seq: u32, time_ms: u32, state: GamepadState },
    Feedback {
        session: u32,
        echo_time_ms: u32,
        strong: u8,
        weak: u8,
        loss_permille: u16,
        max_gap_ms: u16,
    },
    Bye { session: u32 },
    Stats {
        session: u32,
        gaps_over_30ms: u16,
        pc_scans: u16,
        gaps_in_scan: u16,
        flags: u16,
    },
}

pub fn decode(bytes: &[u8]) -> Option<Packet> {
    if bytes.len() < 4 || bytes[0] != MAGIC[0] || bytes[1] != MAGIC[1] || bytes[2] != VERSION {
        return None;
    }
    match bytes[3] {
        TYPE_BEACON => {
            let (id, name) = decode_named(bytes)?;
            Some(Packet::Beacon { pc_id: id, name })
        }
        TYPE_HELLO => {
            let (id, name) = decode_named(bytes)?;
            Some(Packet::Hello {
                client_id: id,
                name,
            })
        }
        TYPE_WELCOME => {
            if bytes.len() != WELCOME_SIZE {
                return None;
            }
            Some(Packet::Welcome {
                session: read_u32(bytes, 4),
                slot: bytes[8],
                status: bytes[9],
            })
        }
        TYPE_STATE => {
            if bytes.len() != STATE_SIZE {
                return None;
            }
            Some(Packet::State {
                session: read_u32(bytes, 4),
                seq: read_u32(bytes, 8),
                time_ms: read_u32(bytes, 12),
                state: GamepadState {
                    buttons: read_u16(bytes, 16),
                    lt: bytes[18],
                    rt: bytes[19],
                    lx: read_i16(bytes, 20),
                    ly: read_i16(bytes, 22),
                    rx: read_i16(bytes, 24),
                    ry: read_i16(bytes, 26),
                },
            })
        }
        TYPE_FEEDBACK => {
            if bytes.len() != FEEDBACK_SIZE_V1 && bytes.len() != FEEDBACK_SIZE {
                return None;
            }
            let (loss_permille, max_gap_ms) = if bytes.len() == FEEDBACK_SIZE {
                (read_u16(bytes, 14), read_u16(bytes, 16))
            } else {
                (0, 0)
            };
            Some(Packet::Feedback {
                session: read_u32(bytes, 4),
                echo_time_ms: read_u32(bytes, 8),
                strong: bytes[12],
                weak: bytes[13],
                loss_permille,
                max_gap_ms,
            })
        }
        TYPE_BYE => {
            if bytes.len() != BYE_SIZE {
                return None;
            }
            Some(Packet::Bye {
                session: read_u32(bytes, 4),
            })
        }
        TYPE_STATS => {
            if bytes.len() != STATS_SIZE {
                return None;
            }
            Some(Packet::Stats {
                session: read_u32(bytes, 4),
                gaps_over_30ms: read_u16(bytes, 8),
                pc_scans: read_u16(bytes, 10),
                gaps_in_scan: read_u16(bytes, 12),
                flags: read_u16(bytes, 14),
            })
        }
        _ => None,
    }
}

pub fn encode_beacon(pc_id: u32, name: &str) -> Vec<u8> {
    encode_named(TYPE_BEACON, pc_id, name)
}

#[allow(dead_code)]
pub fn encode_hello(client_id: u32, name: &str) -> Vec<u8> {
    encode_named(TYPE_HELLO, client_id, name)
}

pub fn encode_welcome(session: u32, slot: u8, status: u8) -> Vec<u8> {
    let mut out = Vec::with_capacity(WELCOME_SIZE);
    out.extend_from_slice(&[MAGIC[0], MAGIC[1], VERSION, TYPE_WELCOME]);
    out.extend_from_slice(&session.to_le_bytes());
    out.push(slot);
    out.push(status);
    out
}

#[allow(dead_code)]
pub fn encode_state(session: u32, seq: u32, time_ms: u32, state: &GamepadState) -> [u8; STATE_SIZE] {
    let mut out = [0u8; STATE_SIZE];
    out[0] = MAGIC[0];
    out[1] = MAGIC[1];
    out[2] = VERSION;
    out[3] = TYPE_STATE;
    out[4..8].copy_from_slice(&session.to_le_bytes());
    out[8..12].copy_from_slice(&seq.to_le_bytes());
    out[12..16].copy_from_slice(&time_ms.to_le_bytes());
    out[16..18].copy_from_slice(&state.buttons.to_le_bytes());
    out[18] = state.lt;
    out[19] = state.rt;
    out[20..22].copy_from_slice(&state.lx.to_le_bytes());
    out[22..24].copy_from_slice(&state.ly.to_le_bytes());
    out[24..26].copy_from_slice(&state.rx.to_le_bytes());
    out[26..28].copy_from_slice(&state.ry.to_le_bytes());
    out
}

pub fn encode_feedback(
    session: u32,
    echo_time_ms: u32,
    strong: u8,
    weak: u8,
    loss_permille: u16,
    max_gap_ms: u16,
) -> Vec<u8> {
    let mut out = Vec::with_capacity(FEEDBACK_SIZE);
    out.extend_from_slice(&[MAGIC[0], MAGIC[1], VERSION, TYPE_FEEDBACK]);
    out.extend_from_slice(&session.to_le_bytes());
    out.extend_from_slice(&echo_time_ms.to_le_bytes());
    out.push(strong);
    out.push(weak);
    out.extend_from_slice(&loss_permille.to_le_bytes());
    out.extend_from_slice(&max_gap_ms.to_le_bytes());
    out
}

#[cfg(test)]
pub fn encode_feedback_v1(session: u32, echo_time_ms: u32, strong: u8, weak: u8) -> Vec<u8> {
    let mut out = Vec::with_capacity(FEEDBACK_SIZE_V1);
    out.extend_from_slice(&[MAGIC[0], MAGIC[1], VERSION, TYPE_FEEDBACK]);
    out.extend_from_slice(&session.to_le_bytes());
    out.extend_from_slice(&echo_time_ms.to_le_bytes());
    out.push(strong);
    out.push(weak);
    out
}

#[allow(dead_code)]
pub fn encode_bye(session: u32) -> Vec<u8> {
    let mut out = Vec::with_capacity(BYE_SIZE);
    out.extend_from_slice(&[MAGIC[0], MAGIC[1], VERSION, TYPE_BYE]);
    out.extend_from_slice(&session.to_le_bytes());
    out
}

pub fn encode_stats(
    session: u32,
    gaps_over_30ms: u16,
    pc_scans: u16,
    gaps_in_scan: u16,
    flags: u16,
) -> Vec<u8> {
    let mut out = Vec::with_capacity(STATS_SIZE);
    out.extend_from_slice(&[MAGIC[0], MAGIC[1], VERSION, TYPE_STATS]);
    out.extend_from_slice(&session.to_le_bytes());
    out.extend_from_slice(&gaps_over_30ms.to_le_bytes());
    out.extend_from_slice(&pc_scans.to_le_bytes());
    out.extend_from_slice(&gaps_in_scan.to_le_bytes());
    out.extend_from_slice(&flags.to_le_bytes());
    out
}

fn encode_named(pkt_type: u8, id: u32, name: &str) -> Vec<u8> {
    let truncated = truncate_utf8(name, MAX_NAME_BYTES);
    let mut out = Vec::with_capacity(9 + truncated.len());
    out.extend_from_slice(&[MAGIC[0], MAGIC[1], VERSION, pkt_type]);
    out.extend_from_slice(&id.to_le_bytes());
    out.push(truncated.len() as u8);
    out.extend_from_slice(truncated);
    out
}

fn decode_named(bytes: &[u8]) -> Option<(u32, String)> {
    if bytes.len() < 9 {
        return None;
    }
    let name_len = bytes[8] as usize;
    if name_len > MAX_NAME_BYTES || bytes.len() != 9 + name_len {
        return None;
    }
    let id = read_u32(bytes, 4);
    let name = std::str::from_utf8(&bytes[9..9 + name_len]).ok()?.to_string();
    Some((id, name))
}

fn truncate_utf8(s: &str, max_bytes: usize) -> &[u8] {
    let bytes = s.as_bytes();
    if bytes.len() <= max_bytes {
        return bytes;
    }
    let mut end = max_bytes;
    while end > 0 && (bytes[end] & 0xC0) == 0x80 {
        end -= 1;
    }
    &bytes[..end]
}

fn read_u16(b: &[u8], off: usize) -> u16 {
    u16::from_le_bytes([b[off], b[off + 1]])
}

fn read_i16(b: &[u8], off: usize) -> i16 {
    i16::from_le_bytes([b[off], b[off + 1]])
}

fn read_u32(b: &[u8], off: usize) -> u32 {
    u32::from_le_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]])
}

#[cfg(test)]
#[path = "proto_tests.rs"]
mod tests;
