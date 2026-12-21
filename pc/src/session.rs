use crate::proto::{
    self, GamepadState, Packet, WELCOME_DRIVER_ERROR, WELCOME_DRIVER_MISSING, WELCOME_FULL,
    WELCOME_OK,
};
use crate::sink::{DriverStatus, PadSink, SinkError};
pub use crate::slot::SlotView;
use crate::slot::{PendingState, SlotEntry};
use crate::stats::ScanHistory;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

pub const MAX_SLOTS: usize = 4;
pub const NEUTRAL_TIMEOUT: Duration = Duration::from_millis(500);
pub const UNPLUG_TIMEOUT: Duration = Duration::from_secs(10);
pub const FEEDBACK_INTERVAL: Duration = Duration::from_millis(200);
pub const STATS_INTERVAL: Duration = Duration::from_secs(1);

pub struct OutgoingPacket {
    pub to: SocketAddr,
    pub bytes: Vec<u8>,
}

pub fn is_seq_newer(seq: u32, last: u32) -> bool {
    (seq.wrapping_sub(last) as i32) > 0
}

pub struct SessionManager {
    slots: Vec<Option<SlotEntry>>,
    next_session: u32,
    scan_history: Arc<Mutex<ScanHistory>>,
}

impl SessionManager {
    #[allow(dead_code)]
    pub fn new(seed: u32) -> Self {
        Self::with_scan_history(seed, Arc::new(Mutex::new(ScanHistory::default())))
    }

    pub fn with_scan_history(seed: u32, scan_history: Arc<Mutex<ScanHistory>>) -> Self {
        let initial = if seed == 0 { 1 } else { seed };
        Self {
            slots: (0..MAX_SLOTS).map(|_| None).collect(),
            next_session: initial,
            scan_history,
        }
    }

    pub fn active_views(&self) -> Vec<SlotView> {
        self.slots
            .iter()
            .filter_map(|opt| opt.as_ref())
            .map(|e| SlotView { slot: e.slot, name: e.name.clone(), connected: e.plugged })
            .collect()
    }

    pub fn active_client_ips(&self) -> Vec<Ipv4Addr> {
        self.slots
            .iter()
            .filter_map(|opt| opt.as_ref())
            .filter(|e| e.plugged)
            .filter_map(|e| match e.addr?.ip() {
                IpAddr::V4(v4) => Some(v4),
                IpAddr::V6(_) => None,
            })
            .collect()
    }

    #[allow(dead_code)]
    pub fn handle_packet(
        &mut self,
        src: SocketAddr,
        pkt: Packet,
        now: Instant,
        sink: &mut dyn PadSink,
    ) -> Vec<OutgoingPacket> {
        self.handle_batch(&[(src, pkt)], now, sink)
    }

    /// Processes a drained batch of packets, coalescing contiguous STATE packets per slot while
    /// preserving any button press that appeared only in a skipped packet.
    pub fn handle_batch(
        &mut self,
        batch: &[(SocketAddr, Packet)],
        now: Instant,
        sink: &mut dyn PadSink,
    ) -> Vec<OutgoingPacket> {
        let mut out = Vec::new();
        let mut pending: [Option<PendingState>; MAX_SLOTS] = [None; MAX_SLOTS];
        for (src, pkt) in batch {
            match pkt {
                Packet::State { session, seq, time_ms, state } => {
                    self.accumulate_state(*src, *session, *seq, *time_ms, *state, now, &mut pending);
                }
                Packet::Hello { client_id, name } => {
                    self.flush_pending(&mut pending, now, sink, &mut out);
                    self.handle_hello(*src, *client_id, name.clone(), now, sink, &mut out);
                }
                Packet::Bye { session } => {
                    self.flush_pending(&mut pending, now, sink, &mut out);
                    self.handle_bye(*src, *session, sink);
                }
                Packet::Beacon { .. }
                | Packet::Welcome { .. }
                | Packet::Feedback { .. }
                | Packet::Stats { .. } => {}
            }
        }
        self.flush_pending(&mut pending, now, sink, &mut out);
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
                entry.last_applied_buttons = 0;
                entry.neutral_sent = true;
                continue;
            }
            if silent >= NEUTRAL_TIMEOUT && !entry.neutral_sent {
                let _ = sink.update(entry.slot, &GamepadState::default());
                entry.last_applied_buttons = 0;
                entry.neutral_sent = true;
            }
            // echo_time_ms = 0 for tick() so PC hold time never inflates RTT.
            entry.maybe_push_feedback(0, now, sink, &mut out, false);
            entry.maybe_push_stats(now, &self.scan_history, &mut out);
        }
        out
    }

    #[allow(clippy::too_many_arguments)]
    fn accumulate_state(
        &mut self,
        src: SocketAddr,
        session: u32,
        seq: u32,
        time_ms: u32,
        state: GamepadState,
        now: Instant,
        pending: &mut [Option<PendingState>; MAX_SLOTS],
    ) {
        let Some(idx) = self.slots.iter().position(|opt| {
            opt.as_ref().is_some_and(|e| e.plugged && e.session == session && e.addr == Some(src))
        }) else {
            return;
        };
        let entry = self.slots[idx].as_mut().unwrap();
        if entry.has_seq && !is_seq_newer(seq, entry.last_seq) {
            return;
        }
        let (seq_delta, gap_ms) = if entry.has_seq {
            let delta = seq.wrapping_sub(entry.last_seq);
            let gap = now.saturating_duration_since(entry.last_state_at).as_millis().min(u16::MAX as u128) as u16;
            (delta, Some(gap))
        } else {
            (1, None)
        };
        let prev_state_at = entry.last_state_at;
        let state_changed = state != entry.last_state;
        entry.has_seq = true;
        entry.last_seq = seq;
        entry.last_time_ms = time_ms;
        entry.last_state_at = now;
        entry.last_state = state;
        entry.neutral_sent = false;
        entry.stats.record(seq_delta, gap_ms, now);
        if let Some(gap) = gap_ms {
            let guard = self.scan_history.lock().ok();
            let scans = guard.as_deref().map(|h| h.windows()).unwrap_or(&[]);
            entry.gap_tracker.record_gap(gap, state_changed, prev_state_at, now, scans);
        }

        let slot_pending = pending[idx].get_or_insert(PendingState {
            newest: state,
            rising_edges: 0,
            running_buttons: entry.last_applied_buttons,
        });
        slot_pending.rising_edges |= state.buttons & !slot_pending.running_buttons;
        slot_pending.running_buttons = state.buttons;
        slot_pending.newest = state;
    }

    fn flush_pending(
        &mut self,
        pending: &mut [Option<PendingState>; MAX_SLOTS],
        now: Instant,
        sink: &mut dyn PadSink,
        out: &mut Vec<OutgoingPacket>,
    ) {
        for (idx, item) in pending.iter_mut().enumerate() {
            let Some(ps) = item.take() else { continue };
            let Some(entry) = self.slots[idx].as_mut() else { continue };
            let missed = ps.rising_edges & !ps.newest.buttons;
            if missed != 0 {
                let mut pulse = ps.newest;
                pulse.buttons |= missed;
                let _ = sink.update(entry.slot, &pulse);
            }
            let _ = sink.update(entry.slot, &ps.newest);
            entry.last_applied_buttons = ps.newest.buttons;
            let echo_ms = entry.last_time_ms;
            entry.maybe_push_feedback(echo_ms, now, sink, out, true);
        }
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
        out.push(OutgoingPacket { to, bytes: proto::encode_welcome(0, 0, status) });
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
        if let Some(idx) = self.slots.iter().position(|opt| opt.as_ref().is_some_and(|e| e.client_id == client_id)) {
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
            let scan_base = self.scan_history.lock().map(|h| h.total_scans()).unwrap_or(0);
            entry.reset_for_hello(name, src, session, now, scan_base);
            out.push(OutgoingPacket { to: src, bytes: proto::encode_welcome(session, entry.slot, WELCOME_OK) });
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
        let scan_base = self.scan_history.lock().map(|h| h.total_scans()).unwrap_or(0);
        self.slots[idx] = Some(SlotEntry::new(slot_num, client_id, name, src, session, now, scan_base));
        out.push(OutgoingPacket { to: src, bytes: proto::encode_welcome(session, slot_num, WELCOME_OK) });
    }

    fn handle_bye(&mut self, src: SocketAddr, session: u32, sink: &mut dyn PadSink) {
        if let Some(idx) = self.slots.iter().position(|opt| {
            opt.as_ref().is_some_and(|e| e.plugged && e.session == session && e.addr == Some(src))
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
