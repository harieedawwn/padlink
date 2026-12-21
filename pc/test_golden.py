"""Sends HELLO and the shared golden STATE packet to a running LogSink receiver over localhost.

Usage:
    cargo run --manifest-path pc/Cargo.toml -- --log
    python pc/test_golden.py
"""
import pathlib
import socket
import struct
import sys

GOLDEN_PATH = pathlib.Path(__file__).resolve().parent.parent / "seed" / "udp_golden_state.hex"
GOLDEN_STATS_PATH = pathlib.Path(__file__).resolve().parent.parent / "seed" / "udp_golden_stats.hex"
PC_ADDR = ("127.0.0.1", 47800)


def main() -> int:
    golden = bytes.fromhex(GOLDEN_PATH.read_text(encoding="utf-8").strip())
    assert len(golden) == 28, f"Expected 28 bytes, got {len(golden)}"
    golden_stats = bytes.fromhex(GOLDEN_STATS_PATH.read_text(encoding="utf-8").strip())
    assert len(golden_stats) == 16 and golden_stats[:4] == b"PL\x01\x13"
    s_sess, s_gaps, s_scans, s_gap_scan, s_flags = struct.unpack("<IHHHH", golden_stats[4:16])
    assert (s_sess, s_gaps, s_scans, s_gap_scan, s_flags) == (0x11223344, 12, 3, 2, 0x0007)

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.bind(("127.0.0.1", 0))
    sock.settimeout(2.0)

    # 1. HELLO
    name = "GoldenTest".encode("utf-8")
    hello = bytes([0x50, 0x4C, 0x01, 0x02]) + struct.pack("<IB", 0xCAFEBABE, len(name)) + name
    sock.sendto(hello, PC_ADDR)
    data, _ = sock.recvfrom(256)
    assert len(data) == 10 and data[:4] == b"PL\x01\x03", f"Unexpected WELCOME: {data.hex()}"
    session, slot, status = struct.unpack("<IBB", data[4:10])
    assert status == 0 and 1 <= slot <= 4, f"WELCOME refused: slot={slot} status={status}"
    print(f"WELCOME ok: session=0x{session:08X} slot={slot}")

    # 2. Rewrite session ID in golden STATE bytes (offset 4..8) and verify payload bytes match
    state_pkt = bytearray(golden)
    state_pkt[4:8] = struct.pack("<I", session)
    assert state_pkt[8:] == golden[8:]
    sock.sendto(state_pkt, PC_ADDR)

    # 3. Expect extended FEEDBACK (18 bytes) echoing timeMs = 1000
    fb, _ = sock.recvfrom(256)
    assert len(fb) == 18 and fb[:4] == b"PL\x01\x11", f"Unexpected FEEDBACK: {fb.hex()}"
    fb_session, echo_ms, strong, weak, loss_permille, max_gap_ms = struct.unpack("<IIBBHH", fb[4:18])
    assert fb_session == session and echo_ms == 1000, (
        f"FEEDBACK mismatch: session=0x{fb_session:08X} echo={echo_ms}"
    )
    print(
        f"FEEDBACK ok: echoTimeMs={echo_ms} strong={strong} weak={weak} "
        f"loss={loss_permille}‰ maxGap={max_gap_ms}ms"
    )

    # 4. BYE
    bye = bytes([0x50, 0x4C, 0x01, 0x12]) + struct.pack("<I", session)
    sock.sendto(bye, PC_ADDR)
    return 0


if __name__ == "__main__":
    sys.exit(main())
