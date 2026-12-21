//! Dynamic `wlanapi.dll` session tuning and ACM scan monitoring for Windows.
//! Active only while a phone is linked and the PC is on Wi-Fi. Never touches
//! `wlan_intf_opcode_autoconf_enabled` or invokes `netsh`.

#[allow(dead_code)]
pub const FLAG_PC_ON_WIFI: u16 = 0x0001;
#[allow(dead_code)]
pub const FLAG_MEDIA_STREAMING_OK: u16 = 0x0002;
#[allow(dead_code)]
pub const FLAG_BG_SCAN_DISABLED_OK: u16 = 0x0004;

#[cfg(windows)]
mod imp {
    use super::{FLAG_BG_SCAN_DISABLED_OK, FLAG_MEDIA_STREAMING_OK, FLAG_PC_ON_WIFI};
    use crate::stats::ScanHistory;
    use std::ffi::c_void;
    use std::mem::transmute;
    use std::ptr::null_mut;
    use std::sync::{Arc, Mutex, OnceLock};
    use std::time::Instant;

    const WLAN_API_VERSION_2: u32 = 2;
    const WLAN_INTERFACE_STATE_CONNECTED: u32 = 1;
    const WLAN_INTF_OPCODE_BACKGROUND_SCAN_ENABLED: u32 = 2;
    const WLAN_INTF_OPCODE_MEDIA_STREAMING_MODE: u32 = 3;
    const WLAN_NOTIFICATION_SOURCE_NONE: u32 = 0x0000_0000;
    const WLAN_NOTIFICATION_SOURCE_ACM: u32 = 0x0000_0008;
    const WLAN_NOTIFICATION_ACM_SCAN_COMPLETE: u32 = 7;
    const WLAN_NOTIFICATION_ACM_SCAN_FAIL: u32 = 8;
    const WLAN_NOTIFICATION_ACM_SCAN_LIST_REFRESH: u32 = 26;

    #[repr(C)]
    #[derive(Copy, Clone, Debug, Eq, PartialEq)]
    #[allow(dead_code)]
    struct Guid { data1: u32, data2: u16, data3: u16, data4: [u8; 8] }

    #[repr(C)]
    #[allow(dead_code)]
    struct WlanInterfaceInfo {
        interface_guid: Guid,
        str_interface_description: [u16; 256],
        is_state: u32,
    }

    #[repr(C)]
    #[allow(dead_code)]
    struct WlanInterfaceInfoList {
        dw_number_of_items: u32,
        dw_index: u32,
        interface_info: [WlanInterfaceInfo; 1],
    }

    #[repr(C)]
    #[allow(dead_code)]
    struct WlanNotificationData {
        notification_source: u32,
        notification_code: u32,
        interface_guid: Guid,
        dw_data_size: u32,
        p_data: *mut c_void,
    }

    type WlanNotificationCallback = unsafe extern "system" fn(*mut WlanNotificationData, *mut c_void);
    type FnWlanOpenHandle = unsafe extern "system" fn(u32, *mut c_void, *mut u32, *mut *mut c_void) -> u32;
    type FnWlanCloseHandle = unsafe extern "system" fn(*mut c_void, *mut c_void) -> u32;
    type FnWlanEnumInterfaces = unsafe extern "system" fn(*mut c_void, *mut c_void, *mut *mut WlanInterfaceInfoList) -> u32;
    type FnWlanFreeMemory = unsafe extern "system" fn(*mut c_void);
    type FnWlanSetInterface = unsafe extern "system" fn(*mut c_void, *const Guid, u32, u32, *const c_void, *mut c_void) -> u32;
    type FnWlanRegisterNotification = unsafe extern "system" fn(*mut c_void, u32, i32, Option<WlanNotificationCallback>, *mut c_void, *mut c_void, *mut u32) -> u32;

    #[link(name = "kernel32")]
    extern "system" {
        fn LoadLibraryA(lp_lib_file_name: *const u8) -> *mut c_void;
        fn GetProcAddress(h_module: *mut c_void, lp_proc_name: *const u8) -> *mut c_void;
        fn FreeLibrary(h_lib_module: *mut c_void) -> i32;
    }

    struct WlanApi {
        module: *mut c_void,
        open_handle: FnWlanOpenHandle,
        close_handle: FnWlanCloseHandle,
        enum_interfaces: FnWlanEnumInterfaces,
        free_memory: FnWlanFreeMemory,
        set_interface: FnWlanSetInterface,
        register_notification: FnWlanRegisterNotification,
    }

    unsafe impl Send for WlanApi {}

    impl WlanApi {
        fn load() -> Option<Self> {
            unsafe {
                let module = LoadLibraryA(b"wlanapi.dll\0".as_ptr());
                if module.is_null() { return None; }
                let p_open = GetProcAddress(module, b"WlanOpenHandle\0".as_ptr());
                let p_close = GetProcAddress(module, b"WlanCloseHandle\0".as_ptr());
                let p_enum = GetProcAddress(module, b"WlanEnumInterfaces\0".as_ptr());
                let p_free = GetProcAddress(module, b"WlanFreeMemory\0".as_ptr());
                let p_set = GetProcAddress(module, b"WlanSetInterface\0".as_ptr());
                let p_reg = GetProcAddress(module, b"WlanRegisterNotification\0".as_ptr());
                if p_open.is_null() || p_close.is_null() || p_enum.is_null()
                    || p_free.is_null() || p_set.is_null() || p_reg.is_null()
                {
                    let _ = FreeLibrary(module);
                    return None;
                }
                Some(Self {
                    module,
                    open_handle: transmute::<*mut c_void, FnWlanOpenHandle>(p_open),
                    close_handle: transmute::<*mut c_void, FnWlanCloseHandle>(p_close),
                    enum_interfaces: transmute::<*mut c_void, FnWlanEnumInterfaces>(p_enum),
                    free_memory: transmute::<*mut c_void, FnWlanFreeMemory>(p_free),
                    set_interface: transmute::<*mut c_void, FnWlanSetInterface>(p_set),
                    register_notification: transmute::<*mut c_void, FnWlanRegisterNotification>(p_reg),
                })
            }
        }
    }

    impl Drop for WlanApi {
        fn drop(&mut self) {
            if !self.module.is_null() { unsafe { let _ = FreeLibrary(self.module); } }
        }
    }

    struct ActiveWlanSession { handle: *mut c_void, guids: Vec<Guid> }
    unsafe impl Send for ActiveWlanSession {}

    struct WlanManager {
        load_attempted: bool,
        api: Option<WlanApi>,
        session: Option<ActiveWlanSession>,
    }

    static MANAGER: OnceLock<Mutex<WlanManager>> = OnceLock::new();
    static SCAN_HISTORY: OnceLock<Arc<Mutex<ScanHistory>>> = OnceLock::new();

    fn manager() -> &'static Mutex<WlanManager> {
        MANAGER.get_or_init(|| Mutex::new(WlanManager { load_attempted: false, api: None, session: None }))
    }

    unsafe extern "system" fn acm_callback(data: *mut WlanNotificationData, _ctx: *mut c_void) {
        if data.is_null() { return; }
        let d = &*data;
        if (d.notification_source & WLAN_NOTIFICATION_SOURCE_ACM) == 0 { return; }
        let now = Instant::now();
        if let Some(hist_arc) = SCAN_HISTORY.get() {
            if let Ok(mut hist) = hist_arc.lock() {
                match d.notification_code {
                    WLAN_NOTIFICATION_ACM_SCAN_LIST_REFRESH => hist.record_scan_activity(now),
                    WLAN_NOTIFICATION_ACM_SCAN_COMPLETE | WLAN_NOTIFICATION_ACM_SCAN_FAIL => {
                        hist.record_scan_end(now);
                    }
                    _ => {}
                }
            }
        }
    }

    pub fn init_wlan(scan_history: Arc<Mutex<ScanHistory>>) {
        let _ = SCAN_HISTORY.set(scan_history);
    }

    pub fn sync_for_clients(active_on_wifi: bool) {
        let Ok(mut mgr) = manager().lock() else { return };
        if !active_on_wifi {
            restore_locked(&mut mgr);
            return;
        }
        if mgr.session.is_some() { return; }
        if !mgr.load_attempted {
            mgr.load_attempted = true;
            mgr.api = WlanApi::load();
            if mgr.api.is_none() { eprintln!("[wlan] wlanapi.dll unavailable"); }
        }
        let Some(api) = mgr.api.as_ref() else { return };
        let (mut negotiated, mut handle): (u32, *mut c_void) = (0, null_mut());
        let rc = unsafe { (api.open_handle)(WLAN_API_VERSION_2, null_mut(), &mut negotiated, &mut handle) };
        if rc != 0 || handle.is_null() {
            eprintln!("[wlan] WlanOpenHandle rc={rc}");
            return;
        }

        let mut list_ptr: *mut WlanInterfaceInfoList = null_mut();
        let enum_rc = unsafe { (api.enum_interfaces)(handle, null_mut(), &mut list_ptr) };
        let mut guids = Vec::new();
        if enum_rc == 0 && !list_ptr.is_null() {
            unsafe {
                let count = (*list_ptr).dw_number_of_items as usize;
                let base = (*list_ptr).interface_info.as_ptr();
                for i in 0..count {
                    let info = &*base.add(i);
                    if info.is_state == WLAN_INTERFACE_STATE_CONNECTED { guids.push(info.interface_guid); }
                }
                (api.free_memory)(list_ptr.cast::<c_void>());
            }
        } else {
            eprintln!("[wlan] WlanEnumInterfaces rc={enum_rc}");
        }

        if guids.is_empty() {
            unsafe { let _ = (api.close_handle)(handle, null_mut()); }
            set_flags(0);
            return;
        }

        let reg_rc = unsafe {
            (api.register_notification)(handle, WLAN_NOTIFICATION_SOURCE_ACM, 0, Some(acm_callback), null_mut(), null_mut(), null_mut())
        };
        eprintln!("[wlan] WlanRegisterNotification ACM rc={reg_rc}");

        let mut flags = FLAG_PC_ON_WIFI;
        let (true_val, false_val): (u32, u32) = (1, 0);
        for guid in &guids {
            let rc_media = unsafe {
                (api.set_interface)(handle, guid, WLAN_INTF_OPCODE_MEDIA_STREAMING_MODE, 4, (&true_val as *const u32).cast::<c_void>(), null_mut())
            };
            if rc_media == 0 { flags |= FLAG_MEDIA_STREAMING_OK; }
            let rc_scan = unsafe {
                (api.set_interface)(handle, guid, WLAN_INTF_OPCODE_BACKGROUND_SCAN_ENABLED, 4, (&false_val as *const u32).cast::<c_void>(), null_mut())
            };
            if rc_scan == 0 { flags |= FLAG_BG_SCAN_DISABLED_OK; }
            eprintln!("[wlan] apply media_streaming=1 rc={rc_media} bg_scan=0 rc={rc_scan}");
        }
        set_flags(flags);
        mgr.session = Some(ActiveWlanSession { handle, guids });
    }

    pub fn restore_and_close_now() {
        if let Ok(mut mgr) = manager().lock() { restore_locked(&mut mgr); }
    }

    fn restore_locked(mgr: &mut WlanManager) {
        let Some(sess) = mgr.session.take() else { set_flags(0); return };
        if let Some(api) = mgr.api.as_ref() {
            let (false_val, true_val): (u32, u32) = (0, 1);
            for guid in &sess.guids {
                let rc_media = unsafe {
                    (api.set_interface)(sess.handle, guid, WLAN_INTF_OPCODE_MEDIA_STREAMING_MODE, 4, (&false_val as *const u32).cast::<c_void>(), null_mut())
                };
                let rc_scan = unsafe {
                    (api.set_interface)(sess.handle, guid, WLAN_INTF_OPCODE_BACKGROUND_SCAN_ENABLED, 4, (&true_val as *const u32).cast::<c_void>(), null_mut())
                };
                eprintln!("[wlan] restore media_streaming=0 rc={rc_media} bg_scan=1 rc={rc_scan}");
            }
            unsafe {
                let _ = (api.register_notification)(sess.handle, WLAN_NOTIFICATION_SOURCE_NONE, 0, None, null_mut(), null_mut(), null_mut());
                let _ = (api.close_handle)(sess.handle, null_mut());
            }
        }
        set_flags(0);
    }

    fn set_flags(flags: u16) {
        if let Some(hist_arc) = SCAN_HISTORY.get() {
            if let Ok(mut hist) = hist_arc.lock() { hist.set_wlan_flags(flags); }
        }
    }
}

#[cfg(not(windows))]
mod imp {
    use crate::stats::ScanHistory;
    use std::sync::{Arc, Mutex};

    pub fn init_wlan(_scan_history: Arc<Mutex<ScanHistory>>) {}
    pub fn sync_for_clients(_active_on_wifi: bool) {}
    pub fn restore_and_close_now() {}
}

pub use imp::{init_wlan, restore_and_close_now, sync_for_clients};
