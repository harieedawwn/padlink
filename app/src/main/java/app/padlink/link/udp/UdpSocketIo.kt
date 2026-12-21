package app.padlink.link.udp

import android.net.Network
import app.padlink.core.PadState
import app.padlink.core.UdpPacket
import app.padlink.core.UdpPacketCodec
import app.padlink.link.ConnectionLog
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns the unbound UDP DatagramSocket and preallocated packet buffers so STATE sends
 * never allocate per event. Selective repeats (+4/+12 ms on discrete changes) are driven
 * by ReportPumpLogic.
 */
internal class UdpSocketIo {
    private val sendLock = Any()
    private val seq = AtomicInteger(0)

    private val stateBuf = ByteArray(UdpPacketCodec.STATE_SIZE)
    private val statePacket = DatagramPacket(stateBuf, stateBuf.size)
    private val recvBuf = ByteArray(UdpConstants.RECV_BUFFER_SIZE)
    private val recvPacket = DatagramPacket(recvBuf, recvBuf.size)

    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var currentTrafficClass = UdpConstants.TRAFFIC_CLASS_EF
    @Volatile var isBoundToNetwork: Boolean = false
        private set

    fun open(bindNetwork: Network? = null): Boolean = synchronized(sendLock) {
        if (socket != null) return true
        socket = createSocket(bindNetwork)
        socket != null
    }

    fun reopen(bindNetwork: Network?): Boolean = synchronized(sendLock) {
        try {
            socket?.close()
        } catch (_: Throwable) {
        }
        socket = null
        isBoundToNetwork = false
        socket = createSocket(bindNetwork)
        socket != null
    }

    private fun createSocket(bindNetwork: Network?): DatagramSocket? {
        var bound = false
        var sock = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                trafficClass = currentTrafficClass
                soTimeout = UdpConstants.RECV_TIMEOUT_IDLE_MS
            }
        } catch (_: Throwable) {
            return null
        }
        if (bindNetwork != null) {
            try {
                bindNetwork.bindSocket(sock)
                bound = true
                ConnectionLog.record("udp_wifi_bind ok=true")
            } catch (t: Throwable) {
                ConnectionLog.record("udp_wifi_bind ok=false err=${t.javaClass.simpleName}")
                try {
                    sock.close()
                } catch (_: Throwable) {
                }
                sock = try {
                    DatagramSocket(null).apply {
                        reuseAddress = true
                        trafficClass = currentTrafficClass
                        soTimeout = UdpConstants.RECV_TIMEOUT_IDLE_MS
                    }
                } catch (_: Throwable) {
                    return null
                }
            }
        }
        return try {
            sock.bind(InetSocketAddress(UdpConstants.PHONE_PORT))
            isBoundToNetwork = bound
            sock
        } catch (_: Throwable) {
            try {
                sock.close()
            } catch (_: Throwable) {
            }
            isBoundToNetwork = false
            null
        }
    }

    fun close() = synchronized(sendLock) {
        try {
            socket?.close()
        } catch (_: Throwable) {
        }
        socket = null
        isBoundToNetwork = false
    }

    fun setTrafficClass(tc: Int): Boolean = synchronized(sendLock) {
        currentTrafficClass = tc
        val sock = socket ?: return false
        return try {
            sock.trafficClass = tc
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun sendState(session: Int, addr: InetAddress, port: Int, state: PadState, now: Long): Boolean {
        synchronized(sendLock) {
            val sock = socket ?: return false
            val ts = now.toInt().let { if (it == 0) 1 else it }
            val len = UdpPacketCodec.encodeState(session, seq.incrementAndGet(), ts, state, stateBuf)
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
        sock.soTimeout = if (isConnected) {
            UdpConstants.RECV_TIMEOUT_CONNECTED_MS
        } else {
            UdpConstants.RECV_TIMEOUT_IDLE_MS
        }
        recvPacket.length = recvBuf.size
        sock.receive(recvPacket)
        val pkt = UdpPacketCodec.decode(recvBuf, recvPacket.length) ?: return null
        return ReceivedDatagram(pkt, recvPacket.address, recvPacket.port)
    }
}

internal data class ReceivedDatagram(
    val packet: UdpPacket,
    val address: InetAddress,
    val port: Int,
)
