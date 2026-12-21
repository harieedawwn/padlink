use std::time::{Duration, Instant};

const BUCKET_DURATION: Duration = Duration::from_secs(1);
pub const GAP_THRESHOLD_MS: u16 = 30;
const SCAN_LOOKBACK: Duration = Duration::from_secs(2);
const SCAN_COALESCE_WINDOW: Duration = Duration::from_millis(2500);
const MAX_SCAN_WINDOWS: usize = 64;
const MAX_RECENT_GAPS: usize = 64;

#[derive(Default)]
struct Bucket {
    expected: u32,
    lost: u32,
    max_gap_ms: u16,
}

/// Two-bucket (previous 1 s + current 1 s) rolling packet-loss and gap tracker.
pub struct LossWindow {
    started_at: Instant,
    prev: Bucket,
    curr: Bucket,
}

impl LossWindow {
    pub fn new(now: Instant) -> Self {
        Self {
            started_at: now,
            prev: Bucket::default(),
            curr: Bucket::default(),
        }
    }

    pub fn record(&mut self, seq_delta: u32, gap_ms: Option<u16>, now: Instant) {
        self.rotate(now);
        let delta = seq_delta.max(1);
        self.curr.expected = self.curr.expected.saturating_add(delta);
        if delta > 1 {
            self.curr.lost = self.curr.lost.saturating_add(delta - 1);
        }
        if let Some(gap) = gap_ms {
            if gap > self.curr.max_gap_ms {
                self.curr.max_gap_ms = gap;
            }
        }
    }

    pub fn metrics(&mut self, now: Instant) -> (u16, u16) {
        self.rotate(now);
        let expected = self.prev.expected.saturating_add(self.curr.expected);
        let lost = self.prev.lost.saturating_add(self.curr.lost);
        let loss_permille = if expected == 0 {
            0
        } else {
            (((lost as u64) * 1000) / (expected as u64)).min(1000) as u16
        };
        let max_gap = self.prev.max_gap_ms.max(self.curr.max_gap_ms);
        (loss_permille, max_gap)
    }

    fn rotate(&mut self, now: Instant) {
        let elapsed = now.saturating_duration_since(self.started_at);
        if elapsed < BUCKET_DURATION {
            return;
        }
        if elapsed >= BUCKET_DURATION * 2 {
            self.prev = Bucket::default();
            self.curr = Bucket::default();
            self.started_at = now;
        } else {
            self.prev = std::mem::take(&mut self.curr);
            self.started_at += BUCKET_DURATION;
        }
    }
}

#[derive(Copy, Clone, Debug)]
pub struct ScanWindow {
    pub start: Instant,
    pub end: Instant,
}

/// Records WLAN ACM scan start/end intervals and total scan count.
#[derive(Default)]
pub struct ScanHistory {
    windows: Vec<ScanWindow>,
    pending_start: Option<Instant>,
    last_scan_at: Option<Instant>,
    total_scans: u16,
    wlan_flags: u16,
}

impl ScanHistory {
    #[allow(dead_code)]
    pub fn set_wlan_flags(&mut self, flags: u16) {
        self.wlan_flags = flags;
    }

    pub fn wlan_flags(&self) -> u16 {
        self.wlan_flags
    }

    pub fn total_scans(&self) -> u16 {
        self.total_scans
    }

    pub fn windows(&self) -> &[ScanWindow] {
        &self.windows
    }

    #[allow(dead_code)]
    pub fn record_scan_activity(&mut self, now: Instant) {
        if self.pending_start.is_none() {
            self.pending_start = Some(now);
        }
    }

    #[allow(dead_code)]
    pub fn record_scan_end(&mut self, end: Instant) {
        let start = self
            .pending_start
            .take()
            .filter(|s| end.saturating_duration_since(*s) <= Duration::from_secs(5))
            .unwrap_or_else(|| end.checked_sub(SCAN_LOOKBACK).unwrap_or(end));
        let is_new_scan = self
            .last_scan_at
            .map(|prev| end.saturating_duration_since(prev) >= SCAN_COALESCE_WINDOW)
            .unwrap_or(true);
        if is_new_scan {
            self.total_scans = self.total_scans.wrapping_add(1);
        }
        self.last_scan_at = Some(end);
        self.push_window(ScanWindow { start, end });
    }

    #[cfg(test)]
    pub fn record_explicit_window(&mut self, start: Instant, end: Instant) {
        self.total_scans = self.total_scans.wrapping_add(1);
        self.last_scan_at = Some(end);
        self.push_window(ScanWindow { start, end });
    }

    fn push_window(&mut self, w: ScanWindow) {
        if self.windows.len() >= MAX_SCAN_WINDOWS {
            self.windows.remove(0);
        }
        self.windows.push(w);
    }
}

#[derive(Copy, Clone)]
struct RecordedGap {
    start: Instant,
    end: Instant,
    attributed_to_scan: bool,
}

/// Counts STATE gaps > 30 ms while the phone is on its fast (<= 20 ms) keep-alive/active stream,
/// and attributes gaps whose interval overlaps any PC WLAN scan window.
#[derive(Default)]
pub struct GapTracker {
    gaps_over_30ms: u16,
    gaps_in_scan: u16,
    fast_cadence: bool,
    idle_repeat_streak: u8,
    recent_gaps: Vec<RecordedGap>,
}

impl GapTracker {
    pub fn record_gap(
        &mut self,
        gap_ms: u16,
        state_changed: bool,
        prev_at: Instant,
        now: Instant,
        scans: &[ScanWindow],
    ) {
        if gap_ms <= GAP_THRESHOLD_MS {
            self.fast_cadence = true;
            self.idle_repeat_streak = 0;
            return;
        }
        if !state_changed && (120..=200).contains(&gap_ms) {
            if self.idle_repeat_streak >= 1 {
                self.fast_cadence = false;
                return;
            }
            self.idle_repeat_streak = self.idle_repeat_streak.saturating_add(1);
            if !self.fast_cadence {
                return;
            }
        } else {
            self.idle_repeat_streak = 0;
        }

        if self.fast_cadence || state_changed {
            self.gaps_over_30ms = self.gaps_over_30ms.wrapping_add(1);
            let in_scan = Self::overlaps_any(prev_at, now, scans);
            if in_scan {
                self.gaps_in_scan = self.gaps_in_scan.wrapping_add(1);
            }
            if self.recent_gaps.len() >= MAX_RECENT_GAPS {
                self.recent_gaps.remove(0);
            }
            self.recent_gaps.push(RecordedGap {
                start: prev_at,
                end: now,
                attributed_to_scan: in_scan,
            });
        }
    }

    pub fn reconcile_scans(&mut self, scans: &[ScanWindow]) {
        for g in &mut self.recent_gaps {
            if !g.attributed_to_scan && Self::overlaps_any(g.start, g.end, scans) {
                g.attributed_to_scan = true;
                self.gaps_in_scan = self.gaps_in_scan.wrapping_add(1);
            }
        }
    }

    pub fn gaps_over_30ms(&self) -> u16 {
        self.gaps_over_30ms
    }

    pub fn gaps_in_scan(&self) -> u16 {
        self.gaps_in_scan
    }

    fn overlaps_any(start: Instant, end: Instant, scans: &[ScanWindow]) -> bool {
        scans.iter().any(|w| end >= w.start && start <= w.end)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn counts_gaps_over_30ms_during_active_20ms_stream_and_ignores_idle_150ms() {
        let t0 = Instant::now();
        let mut tracker = GapTracker::default();
        let mut scans = ScanHistory::default();

        // Active 20 ms keep-alive packets -> no gaps
        tracker.record_gap(20, false, t0, t0 + Duration::from_millis(20), scans.windows());
        tracker.record_gap(20, false, t0 + Duration::from_millis(20), t0 + Duration::from_millis(40), scans.windows());
        assert_eq!(tracker.gaps_over_30ms(), 0);

        // 55 ms stall during active stream -> counted
        let stall_start = t0 + Duration::from_millis(40);
        let stall_end = t0 + Duration::from_millis(95);
        tracker.record_gap(55, false, stall_start, stall_end, scans.windows());
        assert_eq!(tracker.gaps_over_30ms(), 1);
        assert_eq!(tracker.gaps_in_scan(), 0);

        // Scan completes right after the stall -> retrospectively attributed
        scans.record_explicit_window(t0 + Duration::from_millis(30), t0 + Duration::from_millis(120));
        tracker.reconcile_scans(scans.windows());
        assert_eq!(tracker.gaps_in_scan(), 1);
        // Reconciling again must not double count
        tracker.reconcile_scans(scans.windows());
        assert_eq!(tracker.gaps_in_scan(), 1);

        // Sustained 150 ms unchanged idle keep-alive stops counting fake gaps
        let t_idle = t0 + Duration::from_secs(5);
        tracker.record_gap(150, false, t_idle, t_idle + Duration::from_millis(150), scans.windows());
        let after_first = tracker.gaps_over_30ms();
        tracker.record_gap(150, false, t_idle + Duration::from_millis(150), t_idle + Duration::from_millis(300), scans.windows());
        tracker.record_gap(150, false, t_idle + Duration::from_millis(300), t_idle + Duration::from_millis(450), scans.windows());
        assert_eq!(tracker.gaps_over_30ms(), after_first);
    }
}
