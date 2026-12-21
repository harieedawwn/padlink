use crate::proto::{self, GamepadState};
use crate::session::{OutgoingPacket, FEEDBACK_INTERVAL, STATS_INTERVAL};
use crate::sink::PadSink;
use crate::stats::{GapTracker, LossWindow, ScanHistory};
use std::net::SocketAddr;
use std::sync::{Arc, Mutex};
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
    pub last_stats_at: Instant,
    pub has_sent_feedback: bool,
    pub last_rumble: (u8, u8),
    pub last_state: GamepadState,
    pub plugged: bool,
    pub neutral_sent: bool,
    pub stats: LossWindow,
    pub gap_tracker: GapTracker,
    pub scan_base_count: u16,
}

impl SlotEntry {
    pub fn new(
        slot: u8,
        client_id: u32,
        name: String,
        addr: SocketAddr,
        session: u32,
        now: Instant,
        scan_base_count: u16,
    ) -> Self {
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
            last_stats_at: now,
            has_sent_feedback: false,
            last_rumble: (0, 0),
            last_state: GamepadState::default(),
            plugged: true,
            neutral_sent: false,
            stats: LossWindow::new(now),
            gap_tracker: GapTracker::default(),
            scan_base_count,
        }
    }

    pub fn reset_for_hello(
        &mut self,
        name: String,
        addr: SocketAddr,
        session: u32,
        now: Instant,
        scan_base_count: u16,
    ) {
        self.name = name;
        self.addr = Some(addr);
        self.session = session;
        self.has_seq = false;
        self.last_seq = 0;
        self.last_time_ms = 0;
        self.last_applied_buttons = 0;
        self.last_state_at = now;
        self.last_feedback_at = now;
        self.last_stats_at = now;
        self.has_sent_feedback = false;
        self.last_rumble = (0, 0);
        self.last_state = GamepadState::default();
        self.neutral_sent = false;
        self.stats = LossWindow::new(now);
        self.gap_tracker = GapTracker::default();
        self.scan_base_count = scan_base_count;
    }

    pub fn maybe_push_feedback(
        &mut self,
        echo_time_ms: u32,
        now: Instant,
        sink: &mut dyn PadSink,
        out: &mut Vec<OutgoingPacket>,
        send_if_first: bool,
    ) {
        let Some(addr) = self.addr else { return };
        let rumble = sink.rumble(self.slot).unwrap_or(self.last_rumble);
        let changed = rumble != self.last_rumble;
        let first = send_if_first && !self.has_sent_feedback;
        let due = now.saturating_duration_since(self.last_feedback_at) >= FEEDBACK_INTERVAL;
        if changed || first || due {
            self.last_rumble = rumble;
            self.last_feedback_at = now;
            self.has_sent_feedback = true;
            let (loss_permille, max_gap_ms) = self.stats.metrics(now);
            out.push(OutgoingPacket {
                to: addr,
                bytes: proto::encode_feedback(self.session, echo_time_ms, rumble.0, rumble.1, loss_permille, max_gap_ms),
            });
        }
    }

    pub fn maybe_push_stats(
        &mut self,
        now: Instant,
        scan_history: &Arc<Mutex<ScanHistory>>,
        out: &mut Vec<OutgoingPacket>,
    ) {
        let Some(addr) = self.addr else { return };
        if now.saturating_duration_since(self.last_stats_at) < STATS_INTERVAL {
            return;
        }
        self.last_stats_at = now;
        let (pc_scans, flags) = if let Ok(hist) = scan_history.lock() {
            self.gap_tracker.reconcile_scans(hist.windows());
            (hist.total_scans().wrapping_sub(self.scan_base_count), hist.wlan_flags())
        } else {
            (0, 0)
        };
        out.push(OutgoingPacket {
            to: addr,
            bytes: proto::encode_stats(
                self.session,
                self.gap_tracker.gaps_over_30ms(),
                pc_scans,
                self.gap_tracker.gaps_in_scan(),
                flags,
            ),
        });
    }
}

#[derive(Copy, Clone)]
pub(crate) struct PendingState {
    pub newest: crate::proto::GamepadState,
    pub rising_edges: u16,
    pub running_buttons: u16,
}
