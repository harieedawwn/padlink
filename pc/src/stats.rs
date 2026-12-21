use std::time::{Duration, Instant};

const BUCKET_DURATION: Duration = Duration::from_secs(1);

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
