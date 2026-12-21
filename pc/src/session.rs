use crate::proto::{
    self, GamepadState, Packet, WELCOME_DRIVER_ERROR, WELCOME_DRIVER_MISSING, WELCOME_FULL,
    WELCOME_OK,
};
use crate::sink::{DriverStatus, PadSink, SinkError};
use std::net::SocketAddr;
use std::time::{Duration, Instant};

pub const MAX_SLOTS: usize = 4;
pub const NEUTRAL_TIMEOUT: Duration = Duration::from_millis(500);
pub const UNPLUG_TIMEOUT: Duration = Duration::from_secs(10);
pub const FEEDBACK_INTERVAL: Duration = Duration::from_millis(200);

pub struct OutgoingPacket {
    pub to: SocketAddr,
    pub bytes: Vec<u8>,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct SlotView {
    pub slot: u8,
    pub name: String,
    pub connected: bool,
}

struct SlotEntry {
    slot: u8,
    client_id: u32,
    name: String,
    addr: Option<SocketAddr>,
    session: u32,
    has_seq: bool,
    last_seq: u32,
    last_time_ms: u32,
    last_state_at: Instant,
    last_feedback_at: Instant,
    last_rumble: (u8, u8),
    plugged: bool,
    neutral_sent: bool,
}

pub fn is_seq_newer(seq: u32, last: u32) -> bool {
    (seq.wrapping_sub(last) as i32) > 0
}

pub struct SessionManager {
    slots: Vec<Option<SlotEntry>>,
    next_session: u32,
}

impl SessionManager {
    pub fn new(seed: u32) -> Self {
        let initial = if seed == 0 { 1 } else { seed };
        Self {
            slots: (0..MAX_SLOTS).map(|_| None).collect(),
            next_session: initial,
        }
    }

    pub fn active_views(&self) -> Vec<SlotView> {
        self.slots
            .iter()
            .filter_map(|opt| opt.as_ref())
            .map(|e| SlotView {
                slot: e.slot,
                name: e.name.clone(),
                connected: e.plugged,
            })
            .collect()
    }

    pub fn handle_packet(
        &mut self,
        src: SocketAddr,
        pkt: Packet,
        now: Instant,
        sink: &mut dyn PadSink,
    ) -> Vec<OutgoingPacket> {
        let mut out = Vec::new();
        match pkt {
            Packet::Hello { client_id, name } => {
                self.handle_hello(src, client_id, name, now, sink, &mut out);
            }
            Packet::State {
                session,
                seq,
                time_ms,
                state,
            } => {
                self.handle_state(src, session, seq, time_ms, state, now, sink);
            }
            Packet::Bye { session } => self.handle_bye(src, session, sink),
            Packet::Beacon { .. } | Packet::Welcome { .. } | Packet::Feedback { .. } => {}
        }
        out
    }

    pub fn tick(&mut self, now: Instant, sink: &mut dyn PadSink) -> Vec<OutgoingPacket> {
        let mut out = Vec::new();
        for entry in self.slots.iter_mut().flatten() {
            if !entry.plugged {
                continue;
            }
            let silent = now.saturating_duration_since(entry.last_state_at);
            if silent >= UNPLUG_TIMEOUT {
                let _ = sink.update(entry.slot, &GamepadState::default());
                sink.unplug(entry.slot);
                entry.plugged = false;
                entry.session = 0;
                entry.addr = None;
                entry.neutral_sent = true;
                continue;
            }
            if silent >= NEUTRAL_TIMEOUT && !entry.neutral_sent {
                let _ = sink.update(entry.slot, &GamepadState::default());
                entry.neutral_sent = true;
            }
            if let Some(addr) = entry.addr {
                let rumble = sink.rumble(entry.slot).unwrap_or(entry.last_rumble);
                let changed = rumble != entry.last_rumble;
                let due = now.saturating_duration_since(entry.last_feedback_at) >= FEEDBACK_INTERVAL;
                if changed || due {
                    entry.last_rumble = rumble;
                    entry.last_feedback_at = now;
                    out.push(OutgoingPacket {
                        to: addr,
                        bytes: proto::encode_feedback(
                            entry.session,
                            entry.last_time_ms,
                            rumble.0,
                            rumble.1,
                        ),
                    });
                }
            }
        }
        out
    }

    fn alloc_session(&mut self) -> u32 {
        let s = self.next_session;
        self.next_session = self.next_session.wrapping_add(1);
        if self.next_session == 0 {
            self.next_session = 1;
        }
        s
    }

    fn push_refusal(out: &mut Vec<OutgoingPacket>, to: SocketAddr, status: u8) {
        out.push(OutgoingPacket {
            to,
            bytes: proto::encode_welcome(0, 0, status),
        });
    }

    fn map_sink_err(err: SinkError) -> u8 {
        match err {
            SinkError::DriverMissing => WELCOME_DRIVER_MISSING,
            SinkError::Other => WELCOME_DRIVER_ERROR,
        }
    }

    fn handle_hello(
        &mut self,
        src: SocketAddr,
        client_id: u32,
        name: String,
        now: Instant,
        sink: &mut dyn PadSink,
        out: &mut Vec<OutgoingPacket>,
    ) {
        match sink.driver_status() {
            DriverStatus::Missing => return Self::push_refusal(out, src, WELCOME_DRIVER_MISSING),
            DriverStatus::Error => return Self::push_refusal(out, src, WELCOME_DRIVER_ERROR),
            DriverStatus::Ready => {}
        }

        if let Some(idx) = self
            .slots
            .iter()
            .position(|opt| opt.as_ref().is_some_and(|e| e.client_id == client_id))
        {
            let session = self.alloc_session();
            let entry = self.slots[idx].as_mut().unwrap();
            if !entry.plugged {
                if let Err(e) = sink.plug(entry.slot) {
                    return Self::push_refusal(out, src, Self::map_sink_err(e));
                }
                entry.plugged = true;
            } else {
                let _ = sink.update(entry.slot, &GamepadState::default());
            }
            entry.name = name;
            entry.addr = Some(src);
            entry.session = session;
            entry.has_seq = false;
            entry.last_seq = 0;
            entry.last_time_ms = 0;
            entry.last_state_at = now;
            entry.last_feedback_at = now;
            entry.last_rumble = (0, 0);
            entry.neutral_sent = false;
            out.push(OutgoingPacket {
                to: src,
                bytes: proto::encode_welcome(session, entry.slot, WELCOME_OK),
            });
            return;
        }

        let Some(idx) = self.slots.iter().position(|opt| opt.is_none()) else {
            return Self::push_refusal(out, src, WELCOME_FULL);
        };
        let slot_num = (idx + 1) as u8;
        if let Err(e) = sink.plug(slot_num) {
            return Self::push_refusal(out, src, Self::map_sink_err(e));
        }
        let session = self.alloc_session();
        self.slots[idx] = Some(SlotEntry {
            slot: slot_num,
            client_id,
            name,
            addr: Some(src),
            session,
            has_seq: false,
            last_seq: 0,
            last_time_ms: 0,
            last_state_at: now,
            last_feedback_at: now,
            last_rumble: (0, 0),
            plugged: true,
            neutral_sent: false,
        });
        out.push(OutgoingPacket {
            to: src,
            bytes: proto::encode_welcome(session, slot_num, WELCOME_OK),
        });
    }

    #[allow(clippy::too_many_arguments)]
    fn handle_state(
        &mut self,
        src: SocketAddr,
        session: u32,
        seq: u32,
        time_ms: u32,
        state: GamepadState,
        now: Instant,
        sink: &mut dyn PadSink,
    ) {
        let Some(entry) = self
            .slots
            .iter_mut()
            .flatten()
            .find(|e| e.plugged && e.session == session && e.addr == Some(src))
        else {
            return;
        };
        if entry.has_seq && !is_seq_newer(seq, entry.last_seq) {
            return;
        }
        entry.has_seq = true;
        entry.last_seq = seq;
        entry.last_time_ms = time_ms;
        entry.last_state_at = now;
        entry.neutral_sent = false;
        let _ = sink.update(entry.slot, &state);
    }

    fn handle_bye(&mut self, src: SocketAddr, session: u32, sink: &mut dyn PadSink) {
        if let Some(idx) = self.slots.iter().position(|opt| {
            opt.as_ref()
                .is_some_and(|e| e.plugged && e.session == session && e.addr == Some(src))
        }) {
            let entry = self.slots[idx].take().unwrap();
            let _ = sink.update(entry.slot, &GamepadState::default());
            sink.unplug(entry.slot);
        }
    }
}

#[cfg(test)]
#[path = "session_tests.rs"]
mod tests;
