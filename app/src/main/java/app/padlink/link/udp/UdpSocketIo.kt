package app.padlink.link.udp

import app.padlink.core.PadState
import app.padlink.core.UdpPacket
import app.padlink.core.UdpPacketCodec
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns the UDP DatagramSocket and preallocated packet buffers so STATE sends
 * and +4/+12 ms retransmits never allocate per event.
 */
internal class UdpSocketIo {
    private val sendLock = Any()
    private val seq = AtomicInteger(0)

    private val stateBuf = ByteArray(UdpPacketCodec.STATE_SIZE)
    private val statePacket = DatagramPacket(stateBuf, stateBuf.size)
    private val retryBuf = ByteArray(UdpPacketCodec.STATE_SIZE)
    private val retryPacket = DatagramPacket(retryBuf, retryBuf.size)
    private val recvBuf = ByteArray(UdpConstants.RECV_BUFFER_SIZE)
    private val recvPacket = DatagramPacket(recvBuf, recvBuf.size)

    private val lastSentState = PadState()
    private val retryState = PadState()

    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var retransmitDue1 = 0L
    @Volatile private var retransmitDue2 = 0L

    fun open(): Boolean = synchronized(sendLock) {
        if (socket != null) return true
        socket = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                trafficClass = UdpConstants.TRAFFIC_CLASS_EF
                soTimeout = UdpConstants.RECV_TIMEOUT_IDLE_MS
                bind(InetSocketAddress(UdpConstants.PHONE_PORT))
            }
        } catch (_: Throwable) {
            null
        }
        socket != null
    }

    fun close() = synchronized(sendLock) {
        try {
            socket?.close()
        } catch (_: Throwable) {
        }
        socket = null
        resetState()
    }

    fun resetState() = synchronized(sendLock) {
        retransmitDue1 = 0L
        retransmitDue2 = 0L
        lastSentState.reset()
        retryState.reset()
    }

    fun hasPendingRetransmit(): Boolean = retransmitDue1 > 0L || retransmitDue2 > 0L

    fun sendState(session: Int, addr: InetAddress, port: Int, state: PadState, now: Long): Boolean {
        synchronized(sendLock) {
            val sock = socket ?: return false
            if (!state.contentEquals(lastSentState)) {
                lastSentState.copyFrom(state)
                retryState.copyFrom(state)
                retransmitDue1 = now + UdpConstants.RETRANSMIT_1_MS
                retransmitDue2 = now + UdpConstants.RETRANSMIT_2_MS
            }
            val len = UdpPacketCodec.encodeState(session, seq.incrementAndGet(), now.toInt(), state, stateBuf)
            statePacket.length = len
            statePacket.address = addr
            statePacket.port = port
            return try {
                sock.send(statePacket)
                true
            } catch (_: IOException) {
                false
            }
        }
    }

    fun processRetransmits(session: Int, addr: InetAddress, port: Int, now: Long) {
        val due1 = retransmitDue1
        val due2 = retransmitDue2
        if ((due1 == 0L || now < due1) && (due2 == 0L || now < due2)) return
        synchronized(sendLock) {
            val sock = socket ?: return
            if (retransmitDue2 > 0L && now >= retransmitDue2) {
                retransmitDue1 = 0L
                retransmitDue2 = 0L
                sendRetryLocked(sock, session, addr, port, now)
            } else if (retransmitDue1 > 0L && now >= retransmitDue1) {
                retransmitDue1 = 0L
                sendRetryLocked(sock, session, addr, port, now)
            }
        }
    }

    fun sendControl(bytes: ByteArray, addr: InetAddress, port: Int) {
        synchronized(sendLock) {
            val sock = socket ?: return
            try {
                sock.send(DatagramPacket(bytes, bytes.size, addr, port))
            } catch (_: IOException) {
            }
        }
    }

    fun receive(isConnected: Boolean): ReceivedDatagram? {
        val sock = socket ?: return null
        sock.soTimeout = if (isConnected || hasPendingRetransmit()) {
            UdpConstants.RECV_TIMEOUT_FAST_MS
        } else {
            UdpConstants.RECV_TIMEOUT_IDLE_MS
        }
        recvPacket.length = recvBuf.size
        sock.receive(recvPacket)
        val pkt = UdpPacketCodec.decode(recvBuf, recvPacket.length) ?: return null
        return ReceivedDatagram(pkt, recvPacket.address, recvPacket.port)
    }

    private fun sendRetryLocked(
        sock: DatagramSocket,
        session: Int,
        addr: InetAddress,
        port: Int,
        now: Long,
    ) {
        val len = UdpPacketCodec.encodeState(session, seq.incrementAndGet(), now.toInt(), retryState, retryBuf)
        retryPacket.length = len
        retryPacket.address = addr
        retryPacket.port = port
        try {
            sock.send(retryPacket)
        } catch (_: IOException) {
        }
    }
}

internal data class ReceivedDatagram(
    val packet: UdpPacket,
    val address: InetAddress,
    val port: Int,
)
