use crate::stats::LossWindow;
use std::net::SocketAddr;
use std::time::Instant;

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct SlotView {
    pub slot: u8,
    pub name: String,
    pub connected: bool,
}

pub(crate) struct SlotEntry {
    pub slot: u8,
    pub client_id: u32,
    pub name: String,
    pub addr: Option<SocketAddr>,
    pub session: u32,
    pub has_seq: bool,
    pub last_seq: u32,
    pub last_time_ms: u32,
    pub last_applied_buttons: u16,
    pub last_state_at: Instant,
    pub last_feedback_at: Instant,
    pub has_sent_feedback: bool,
    pub last_rumble: (u8, u8),
    pub plugged: bool,
    pub neutral_sent: bool,
    pub stats: LossWindow,
}

impl SlotEntry {
    pub fn new(slot: u8, client_id: u32, name: String, addr: SocketAddr, session: u32, now: Instant) -> Self {
        Self {
            slot,
            client_id,
            name,
            addr: Some(addr),
            session,
            has_seq: false,
            last_seq: 0,
            last_time_ms: 0,
            last_applied_buttons: 0,
            last_state_at: now,
            last_feedback_at: now,
            has_sent_feedback: false,
            last_rumble: (0, 0),
            plugged: true,
            neutral_sent: false,
            stats: LossWindow::new(now),
        }
    }

    pub fn reset_for_hello(&mut self, name: String, addr: SocketAddr, session: u32, now: Instant) {
        self.name = name;
        self.addr = Some(addr);
        self.session = session;
        self.has_seq = false;
        self.last_seq = 0;
        self.last_time_ms = 0;
        self.last_applied_buttons = 0;
        self.last_state_at = now;
        self.last_feedback_at = now;
        self.has_sent_feedback = false;
        self.last_rumble = (0, 0);
        self.neutral_sent = false;
        self.stats = LossWindow::new(now);
    }
}

#[derive(Copy, Clone)]
pub(crate) struct PendingState {
    pub newest: crate::proto::GamepadState,
    pub rising_edges: u16,
    pub running_buttons: u16,
}
