use if_addrs::IfAddr;
use socket2::{Domain, Protocol, SockAddr, Socket, Type};
use std::io;
use std::net::{IpAddr, Ipv4Addr, SocketAddr, UdpSocket};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub const PC_PORT: u16 = 47800;
pub const PHONE_PORT: u16 = 47801;
const RECV_BUFFER_BYTES: usize = 64 * 1024;

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct NetInterface {
    pub name: String,
    pub ip: Ipv4Addr,
    pub netmask: Ipv4Addr,
    pub broadcast: Ipv4Addr,
    pub is_virtual: bool,
}

/// Accepts private, link-local, CGNAT, and loopback (for localhost tests) IPv4 sources.
pub fn is_allowed_source(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => {
            v4.is_private() || v4.is_link_local() || is_cgnat(v4) || v4.is_loopback()
        }
        IpAddr::V6(_) => false,
    }
}

pub fn is_cgnat(ip: Ipv4Addr) -> bool {
    let o = ip.octets();
    o[0] == 100 && (64..=127).contains(&o[1])
}

pub fn is_virtual_adapter(name: &str) -> bool {
    let lower = name.to_ascii_lowercase();
    const PATTERNS: &[&str] = &[
        "vethernet",
        "hyper-v",
        "vmware",
        "virtualbox",
        "vbox",
        "docker",
        "wsl",
        "tailscale",
        "zerotier",
        "tap",
        "tun",
        "bluetooth",
        "npcap",
        "hamachi",
        "radmin",
    ];
    PATTERNS.iter().any(|p| lower.contains(p))
}

pub fn is_same_subnet(ip: Ipv4Addr, iface: &NetInterface) -> bool {
    let mask = u32::from(iface.netmask);
    if mask == 0 {
        return false;
    }
    (u32::from(ip) & mask) == (u32::from(iface.ip) & mask)
}

pub fn is_wifi_interface_name(name: &str) -> bool {
    let lower = name.to_ascii_lowercase();
    lower.contains("wi-fi")
        || lower.contains("wifi")
        || lower.contains("wlan")
        || lower.contains("wireless")
}

pub fn is_any_client_on_wifi(ifaces: &[NetInterface], active_ips: &[Ipv4Addr]) -> bool {
    active_ips.iter().any(|ip| {
        ifaces
            .iter()
            .any(|iface| !iface.is_virtual && is_wifi_interface_name(&iface.name) && is_same_subnet(*ip, iface))
    })
}

pub fn discover_interfaces() -> Vec<NetInterface> {
    let Ok(addrs) = if_addrs::get_if_addrs() else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for iface in addrs {
        let IfAddr::V4(v4) = iface.addr else {
            continue;
        };
        if v4.ip.is_loopback() || v4.ip.is_unspecified() {
            continue;
        }
        let ip_u32 = u32::from(v4.ip);
        let mask_u32 = u32::from(v4.netmask);
        let computed = if mask_u32 != 0 && mask_u32 != u32::MAX {
            Some(Ipv4Addr::from(ip_u32 | !mask_u32))
        } else {
            None
        };
        let bcast = v4
            .broadcast
            .filter(|b| !b.is_unspecified() && *b != Ipv4Addr::BROADCAST)
            .or(computed)
            .unwrap_or(Ipv4Addr::BROADCAST);
        out.push(NetInterface {
            is_virtual: is_virtual_adapter(&iface.name),
            name: iface.name,
            ip: v4.ip,
            netmask: v4.netmask,
            broadcast: bcast,
        });
    }
    out
}

pub fn pick_best_ip(ifaces: &[NetInterface]) -> Ipv4Addr {
    let pick = |pred: fn(&NetInterface) -> bool| ifaces.iter().find(|i| pred(i)).map(|i| i.ip);
    pick(|i| !i.is_virtual && i.ip.is_private())
        .or_else(|| pick(|i| i.ip.is_private()))
        .or_else(|| pick(|i| !i.is_virtual && (is_cgnat(i.ip) || i.ip.is_link_local())))
        .or_else(|| ifaces.first().map(|i| i.ip))
        .unwrap_or(Ipv4Addr::LOCALHOST)
}

pub fn bind_udp(port: u16) -> io::Result<UdpSocket> {
    let sock = Socket::new(Domain::IPV4, Type::DGRAM, Some(Protocol::UDP))?;
    sock.set_broadcast(true)?;
    let _ = sock.set_recv_buffer_size(RECV_BUFFER_BYTES);
    sock.set_read_timeout(Some(Duration::from_millis(20)))?;
    // Do not set SO_REUSEADDR so a second instance fails with AddrInUse on Windows.
    let addr = SocketAddr::from((Ipv4Addr::UNSPECIFIED, port));
    sock.bind(&SockAddr::from(addr))?;
    Ok(sock.into())
}

pub fn is_conn_reset(err: &io::Error) -> bool {
    #[cfg(windows)]
    {
        // WSAECONNRESET: ICMP Port Unreachable on a previous UDP send.
        return err.raw_os_error() == Some(10054);
    }
    #[cfg(not(windows))]
    {
        let _ = err;
        false
    }
}

pub fn send_beacons_filtered(
    sock: &UdpSocket,
    ifaces: &[NetInterface],
    beacon_bytes: &[u8],
    active_ips: &[Ipv4Addr],
) {
    for iface in ifaces {
        if active_ips.iter().any(|ip| is_same_subnet(*ip, iface)) {
            continue;
        }
        let dest = SocketAddr::from((iface.broadcast, PHONE_PORT));
        let _ = sock.send_to(beacon_bytes, dest);
    }
}

pub fn local_hostname() -> String {
    std::env::var("COMPUTERNAME")
        .or_else(|_| std::env::var("HOSTNAME"))
        .ok()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "PadLink-PC".to_string())
}

pub fn generate_pc_id() -> u32 {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .subsec_nanos();
    let pid = std::process::id();
    let mixed = nanos ^ pid.rotate_left(13);
    if mixed == 0 {
        1
    } else {
        mixed
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn allowed_source_checks_rfc_ranges() {
        assert!(is_allowed_source("192.168.1.5".parse().unwrap()));
        assert!(is_allowed_source("10.0.0.2".parse().unwrap()));
        assert!(is_allowed_source("172.16.0.1".parse().unwrap()));
        assert!(is_allowed_source("169.254.10.20".parse().unwrap()));
        assert!(is_allowed_source("100.64.0.1".parse().unwrap()));
        assert!(is_allowed_source("127.0.0.1".parse().unwrap()));
        assert!(!is_allowed_source("8.8.8.8".parse().unwrap()));
        assert!(!is_allowed_source("1.1.1.1".parse().unwrap()));
        assert!(!is_allowed_source("100.63.255.255".parse().unwrap()));
    }

    #[test]
    fn best_ip_prefers_physical_private_interface() {
        let ifaces = vec![
            NetInterface {
                name: "vEthernet (WSL)".into(),
                ip: Ipv4Addr::new(172, 24, 16, 1),
                netmask: Ipv4Addr::new(255, 255, 240, 0),
                broadcast: Ipv4Addr::new(172, 24, 31, 255),
                is_virtual: true,
            },
            NetInterface {
                name: "Wi-Fi".into(),
                ip: Ipv4Addr::new(192, 168, 1, 20),
                netmask: Ipv4Addr::new(255, 255, 255, 0),
                broadcast: Ipv4Addr::new(192, 168, 1, 255),
                is_virtual: false,
            },
        ];
        assert_eq!(pick_best_ip(&ifaces), Ipv4Addr::new(192, 168, 1, 20));
    }

    #[test]
    fn subnet_check_skips_active_interface_only() {
        let wifi = NetInterface {
            name: "Wi-Fi".into(),
            ip: Ipv4Addr::new(192, 168, 1, 20),
            netmask: Ipv4Addr::new(255, 255, 255, 0),
            broadcast: Ipv4Addr::new(192, 168, 1, 255),
            is_virtual: false,
        };
        let usb = NetInterface {
            name: "USB RNDIS".into(),
            ip: Ipv4Addr::new(192, 168, 42, 10),
            netmask: Ipv4Addr::new(255, 255, 255, 0),
            broadcast: Ipv4Addr::new(192, 168, 42, 255),
            is_virtual: false,
        };
        assert!(is_same_subnet(Ipv4Addr::new(192, 168, 1, 55), &wifi));
        assert!(!is_same_subnet(Ipv4Addr::new(192, 168, 1, 55), &usb));
        assert!(is_any_client_on_wifi(&[wifi.clone(), usb.clone()], &[Ipv4Addr::new(192, 168, 1, 55)]));
        assert!(!is_any_client_on_wifi(&[wifi, usb], &[Ipv4Addr::new(192, 168, 42, 129)]));
    }
}
