use crate::proto::GamepadState;
use std::collections::HashMap;

#[derive(Copy, Clone, Debug, Eq, PartialEq)]
pub enum DriverStatus {
    Ready,
    Missing,
    Error,
}

#[derive(Copy, Clone, Debug, Eq, PartialEq)]
pub enum SinkError {
    DriverMissing,
    Other,
}

pub trait PadSink {
    fn driver_status(&mut self) -> DriverStatus;
    fn retry_driver(&mut self) -> bool;
    fn plug(&mut self, slot: u8) -> Result<(), SinkError>;
    fn update(&mut self, slot: u8, state: &GamepadState) -> Result<(), SinkError>;
    fn unplug(&mut self, slot: u8);
    fn rumble(&mut self, slot: u8) -> Option<(u8, u8)>;
}

/// Cross-platform sink used by tests and `--log` mode.
#[derive(Default)]
pub struct LogSink {
    pub states: HashMap<u8, GamepadState>,
    #[cfg(test)]
    pub history: HashMap<u8, Vec<GamepadState>>,
    pub plugged: HashMap<u8, bool>,
    pub rumble_values: HashMap<u8, (u8, u8)>,
    pub driver: Option<DriverStatus>,
    pub verbose: bool,
}

impl LogSink {
    #[allow(dead_code)]
    pub fn new(verbose: bool) -> Self {
        Self {
            states: HashMap::new(),
            #[cfg(test)]
            history: HashMap::new(),
            plugged: HashMap::new(),
            rumble_values: HashMap::new(),
            driver: Some(DriverStatus::Ready),
            verbose,
        }
    }

    #[cfg(test)]
    pub fn set_fake_rumble(&mut self, slot: u8, strong: u8, weak: u8) {
        self.rumble_values.insert(slot, (strong, weak));
    }
}

impl PadSink for LogSink {
    fn driver_status(&mut self) -> DriverStatus {
        self.driver.unwrap_or(DriverStatus::Ready)
    }

    fn retry_driver(&mut self) -> bool {
        self.driver_status() == DriverStatus::Ready
    }

    fn plug(&mut self, slot: u8) -> Result<(), SinkError> {
        if self.driver_status() == DriverStatus::Missing {
            return Err(SinkError::DriverMissing);
        }
        self.plugged.insert(slot, true);
        self.states.insert(slot, GamepadState::default());
        if self.verbose {
            eprintln!("[LogSink] plug slot {slot}");
        }
        Ok(())
    }

    fn update(&mut self, slot: u8, state: &GamepadState) -> Result<(), SinkError> {
        let prev = self.states.insert(slot, *state);
        #[cfg(test)]
        self.history.entry(slot).or_default().push(*state);
        if self.verbose && prev.as_ref() != Some(state) {
            eprintln!(
                "[LogSink] slot {slot} btn=0x{:04X} lt={} rt={} L=({},{}) R=({},{})",
                state.buttons, state.lt, state.rt, state.lx, state.ly, state.rx, state.ry
            );
        }
        Ok(())
    }

    fn unplug(&mut self, slot: u8) {
        self.plugged.remove(&slot);
        self.states.remove(&slot);
        if self.verbose {
            eprintln!("[LogSink] unplug slot {slot}");
        }
    }

    fn rumble(&mut self, slot: u8) -> Option<(u8, u8)> {
        self.rumble_values.get(&slot).copied()
    }
}

#[cfg(windows)]
pub mod vigem {
    use super::{DriverStatus, PadSink, SinkError};
    use crate::proto::GamepadState;
    use std::collections::HashMap;
    use std::sync::atomic::{AtomicU16, Ordering};
    use std::sync::Arc;
    use std::thread;
    use vigem_client::{Client, Error as VigemError, TargetId, XButtons, XGamepad, Xbox360Wired};

    /// Probes driver availability on the housekeeping thread without transferring Client across threads.
    pub fn probe_driver_available() -> bool {
        Client::connect().is_ok()
    }

    struct SlotTarget {
        target: Xbox360Wired<Arc<Client>>,
        rumble: Arc<AtomicU16>,
        notif_thread: Option<thread::JoinHandle<()>>,
    }

    impl SlotTarget {
        fn shutdown(mut self) {
            let _ = self.target.unplug();
            drop(self.target);
            if let Some(handle) = self.notif_thread.take() {
                let _ = handle.join();
            }
        }
    }

    pub struct VigemSink {
        client: Option<Arc<Client>>,
        status: DriverStatus,
        targets: HashMap<u8, SlotTarget>,
    }

    impl VigemSink {
        pub fn new() -> Self {
            let mut sink = Self {
                client: None,
                status: DriverStatus::Missing,
                targets: HashMap::new(),
            };
            sink.try_connect();
            sink
        }

        fn try_connect(&mut self) -> bool {
            match Client::connect() {
                Ok(client) => {
                    self.client = Some(Arc::new(client));
                    self.status = DriverStatus::Ready;
                    true
                }
                Err(VigemError::BusNotFound) => {
                    self.client = None;
                    self.status = DriverStatus::Missing;
                    false
                }
                Err(_) => {
                    self.client = None;
                    self.status = DriverStatus::Error;
                    false
                }
            }
        }
    }

    impl PadSink for VigemSink {
        fn driver_status(&mut self) -> DriverStatus {
            self.status
        }

        fn retry_driver(&mut self) -> bool {
            if self.client.is_some() {
                return true;
            }
            self.try_connect()
        }

        fn plug(&mut self, slot: u8) -> Result<(), SinkError> {
            if let Some(old) = self.targets.remove(&slot) {
                old.shutdown();
            }
            let client = match self.client.as_ref() {
                Some(c) => Arc::clone(c),
                None => return Err(SinkError::DriverMissing),
            };
            let mut target = Xbox360Wired::new(client, TargetId::XBOX360_WIRED);
            target.plugin().map_err(|_| SinkError::Other)?;
            target.wait_ready().map_err(|_| {
                let _ = target.unplug();
                SinkError::Other
            })?;

            let rumble = Arc::new(AtomicU16::new(0));
            let rumble_tx = Arc::clone(&rumble);
            let notif_thread = target.request_notification().ok().map(|req| {
                req.spawn_thread(move |_, data| {
                    let packed = ((data.large_motor as u16) << 8) | (data.small_motor as u16);
                    rumble_tx.store(packed, Ordering::Relaxed);
                })
            });

            self.targets.insert(
                slot,
                SlotTarget {
                    target,
                    rumble,
                    notif_thread,
                },
            );
            Ok(())
        }

        fn update(&mut self, slot: u8, state: &GamepadState) -> Result<(), SinkError> {
            let entry = self.targets.get_mut(&slot).ok_or(SinkError::Other)?;
            let gamepad = XGamepad {
                buttons: XButtons(state.buttons),
                left_trigger: state.lt,
                right_trigger: state.rt,
                thumb_lx: state.lx,
                thumb_ly: state.ly,
                thumb_rx: state.rx,
                thumb_ry: state.ry,
            };
            entry.target.update(&gamepad).map_err(|_| SinkError::Other)
        }

        fn unplug(&mut self, slot: u8) {
            if let Some(entry) = self.targets.remove(&slot) {
                entry.shutdown();
            }
        }

        fn rumble(&mut self, slot: u8) -> Option<(u8, u8)> {
            let entry = self.targets.get(&slot)?;
            let packed = entry.rumble.load(Ordering::Relaxed);
            Some(((packed >> 8) as u8, (packed & 0xFF) as u8))
        }
    }

    impl Drop for VigemSink {
        fn drop(&mut self) {
            let keys: Vec<u8> = self.targets.keys().copied().collect();
            for k in keys {
                if let Some(entry) = self.targets.remove(&k) {
                    entry.shutdown();
                }
            }
        }
    }
}
