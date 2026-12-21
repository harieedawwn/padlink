#[cfg(windows)]
mod imp {
    use std::ffi::c_void;
    use std::mem::size_of;
    use std::process::Command;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::{Arc, OnceLock};

    const CP_UTF8: u32 = 65001;
    const HIGH_PRIORITY_CLASS: u32 = 0x0000_0080;
    const THREAD_PRIORITY_TIME_CRITICAL: i32 = 15;
    const STD_INPUT_HANDLE: u32 = 0xFFFF_FFF6;
    const STD_OUTPUT_HANDLE: u32 = 0xFFFF_FFF5;
    const ENABLE_QUICK_EDIT_MODE: u32 = 0x0040;
    const ENABLE_EXTENDED_FLAGS: u32 = 0x0080;
    const ENABLE_VIRTUAL_TERMINAL_PROCESSING: u32 = 0x0004;

    const PROCESS_POWER_THROTTLING: u32 = 4;
    const POWER_THROTTLING_VERSION_1: u32 = 1;
    const POWER_THROTTLING_EXECUTION_SPEED: u32 = 0x1;
    const POWER_THROTTLING_IGNORE_TIMER_RESOLUTION: u32 = 0x4;

    const CTRL_C_EVENT: u32 = 0;
    const CTRL_BREAK_EVENT: u32 = 1;
    const CTRL_CLOSE_EVENT: u32 = 2;
    const CTRL_LOGOFF_EVENT: u32 = 5;
    const CTRL_SHUTDOWN_EVENT: u32 = 6;

    #[repr(C)]
    #[allow(dead_code)]
    struct ProcessPowerThrottlingState {
        version: u32,
        control_mask: u32,
        state_mask: u32,
    }

    type HandlerRoutine = unsafe extern "system" fn(ctrl_type: u32) -> i32;

    #[link(name = "kernel32")]
    extern "system" {
        fn SetConsoleOutputCP(code_page_id: u32) -> i32;
        fn GetCurrentProcess() -> *mut c_void;
        fn SetPriorityClass(h_process: *mut c_void, dw_priority_class: u32) -> i32;
        fn SetProcessInformation(
            h_process: *mut c_void,
            process_information_class: u32,
            process_information: *mut c_void,
            process_information_size: u32,
        ) -> i32;
        fn GetCurrentThread() -> *mut c_void;
        fn SetThreadPriority(h_thread: *mut c_void, n_priority: i32) -> i32;
        fn GetStdHandle(n_std_handle: u32) -> *mut c_void;
        fn GetConsoleMode(h_console_handle: *mut c_void, lp_mode: *mut u32) -> i32;
        fn SetConsoleMode(h_console_handle: *mut c_void, dw_mode: u32) -> i32;
        fn SetConsoleCtrlHandler(handler_routine: Option<HandlerRoutine>, add: i32) -> i32;
    }

    #[link(name = "winmm")]
    extern "system" {
        fn timeBeginPeriod(u_period: u32) -> u32;
    }

    struct CtrlHook {
        stop: Arc<AtomicBool>,
        on_shutdown: fn(),
    }

    static CTRL_HOOK: OnceLock<CtrlHook> = OnceLock::new();

    unsafe extern "system" fn console_ctrl_handler(ctrl_type: u32) -> i32 {
        match ctrl_type {
            CTRL_C_EVENT | CTRL_BREAK_EVENT | CTRL_CLOSE_EVENT | CTRL_LOGOFF_EVENT
            | CTRL_SHUTDOWN_EVENT => {
                if let Some(hook) = CTRL_HOOK.get() {
                    hook.stop.store(true, Ordering::SeqCst);
                    (hook.on_shutdown)();
                }
                if ctrl_type == CTRL_C_EVENT || ctrl_type == CTRL_BREAK_EVENT {
                    1
                } else {
                    0
                }
            }
            _ => 0,
        }
    }

    pub fn init_windows_console_and_timer(tune: bool) {
        unsafe {
            let _ = SetConsoleOutputCP(CP_UTF8);
            let _ = timeBeginPeriod(1);
            let proc_handle = GetCurrentProcess();
            let _ = SetPriorityClass(proc_handle, HIGH_PRIORITY_CLASS);

            if tune {
            // Disable Windows 11 EcoQoS / timer-resolution throttling when a game covers this console.
            let mut state = ProcessPowerThrottlingState {
                version: POWER_THROTTLING_VERSION_1,
                control_mask: POWER_THROTTLING_EXECUTION_SPEED
                    | POWER_THROTTLING_IGNORE_TIMER_RESOLUTION,
                state_mask: 0,
            };
            let ok = SetProcessInformation(
                proc_handle,
                PROCESS_POWER_THROTTLING,
                (&mut state as *mut ProcessPowerThrottlingState).cast::<c_void>(),
                size_of::<ProcessPowerThrottlingState>() as u32,
            );
            if ok == 0 {
                // Windows 10 does not support IGNORE_TIMER_RESOLUTION; retry with EXECUTION_SPEED only.
                state.control_mask = POWER_THROTTLING_EXECUTION_SPEED;
                let _ = SetProcessInformation(
                    proc_handle,
                    PROCESS_POWER_THROTTLING,
                    (&mut state as *mut ProcessPowerThrottlingState).cast::<c_void>(),
                    size_of::<ProcessPowerThrottlingState>() as u32,
                );
            }
            }

            let stdin = GetStdHandle(STD_INPUT_HANDLE);
            let mut mode: u32 = 0;
            if GetConsoleMode(stdin, &mut mode) != 0 {
                let updated = (mode & !ENABLE_QUICK_EDIT_MODE) | ENABLE_EXTENDED_FLAGS;
                let _ = SetConsoleMode(stdin, updated);
            }
            let stdout = GetStdHandle(STD_OUTPUT_HANDLE);
            let mut out_mode: u32 = 0;
            if GetConsoleMode(stdout, &mut out_mode) != 0 {
                let _ = SetConsoleMode(stdout, out_mode | ENABLE_VIRTUAL_TERMINAL_PROCESSING);
            }
        }
    }

    pub fn install_ctrl_handler(stop: Arc<AtomicBool>, on_shutdown: fn()) {
        let _ = CTRL_HOOK.set(CtrlHook { stop, on_shutdown });
        unsafe {
            let _ = SetConsoleCtrlHandler(Some(console_ctrl_handler), 1);
        }
    }

    pub fn set_current_thread_time_critical() {
        unsafe {
            let _ = SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_TIME_CRITICAL);
        }
    }

    pub fn open_url_once(url: &str) {
        let _ = Command::new("cmd").args(["/c", "start", "", url]).spawn();
    }
}

#[cfg(not(windows))]
mod imp {
    use std::sync::atomic::AtomicBool;
    use std::sync::Arc;

    pub fn init_windows_console_and_timer(_tune: bool) {}
    pub fn install_ctrl_handler(_stop: Arc<AtomicBool>, _on_shutdown: fn()) {}
    pub fn set_current_thread_time_critical() {}
    pub fn open_url_once(_url: &str) {}
}

pub use imp::{
    init_windows_console_and_timer, install_ctrl_handler, open_url_once,
    set_current_thread_time_critical,
};
