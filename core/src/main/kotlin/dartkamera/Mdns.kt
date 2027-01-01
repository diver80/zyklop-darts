package dartkamera

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import kotlin.concurrent.thread

/** Answers for a name such as zyklop.local in the home network (multicast DNS), so that nobody has to type numbers. */
class Mdns(private val ip: Inet4Address, private val found: (String) -> Unit) {
    private val group = InetSocketAddress(InetAddress.getByName("224.0.0.251"), 5353)
    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var stopped = false
    @Volatile private var taken = false
    @Volatile private var name = ""
    @Volatile private var sure = false

    fun start() {
        val s = MulticastSocket(null as java.net.SocketAddress?).apply { reuseAddress = true; bind(InetSocketAddress(5353)) }
        try { val ni = NetworkInterface.getByInetAddress(ip); s.networkInterface = ni; s.joinGroup(group, ni); s.timeToLive = 255 } catch (e: Throwable) { s.close(); throw e }
        socket = s; if (stopped) { s.close(); return }
        thread(isDaemon = true, name = "mdns-in") {
            val p = DatagramPacket(ByteArray(9000), 9000)
            while (!s.isClosed) try {
                p.length = 9000; s.receive(p); val m = p.data.copyOf(p.length)
                if (!sure) { if (claimedByOther(m, name, ip)) taken = true; continue }
                val alone = p.port != 5353 // a simple resolver that only listens on its own port
                answer(m, name, ip, alone)?.let { s.send(if (alone) DatagramPacket(it, it.size, p.socketAddress) else DatagramPacket(it, it.size, group)) }
            } catch (_: Exception) { }
        }
        thread(isDaemon = true, name = "mdns-name") {
            try {
                for (n in listOf("zyklop", "zyklop-2", "zyklop-3", "zyklop-4")) { // a second phone may already be called zyklop
                    name = "$n.local"; taken = false
                    repeat(3) { if (!taken) { val q = question(name); s.send(DatagramPacket(q, q.size, group)); Thread.sleep(250) } }
                    if (!taken) break
                }
                if (taken) return@thread
                sure = true; found(name)
                repeat(2) { val a = record(name, ip); s.send(DatagramPacket(a, a.size, group)); Thread.sleep(1000) }
            } catch (_: Exception) { }
        }
    }

    fun stop() { stopped = true; socket?.close(); socket = null }

    companion object {
        private class Out { val b = ByteArrayOutputStream()
            fun short(v: Int) { b.write(v shr 8); b.write(v) }
            fun name(n: String) { n.split('.').forEach { b.write(it.length); b.write(it.toByteArray()) }; b.write(0) }
            fun address(n: String, ip: Inet4Address, flush: Boolean) { name(n); short(1); short(if (flush) 0x8001 else 1); short(0); short(120); short(4); b.write(ip.address) }
            /** Says that there is no IPv6 address, so that nobody waits for one. */
            fun nothingElse(n: String, flush: Boolean) { name(n); short(47); short(if (flush) 0x8001 else 1); short(0); short(120); val d = Out().apply { name(n); b.write(0); b.write(1); b.write(0x40) }.b.toByteArray(); short(d.size); b.write(d) }
        }

        fun question(n: String) = Out().apply { short(0); short(0); short(1); short(0); short(0); short(0); name(n); short(1); short(1) }.b.toByteArray()
        fun record(n: String, ip: Inet4Address) = Out().apply { short(0); short(0x8400); short(0); short(1); short(0); short(0); address(n, ip, true) }.b.toByteArray()

        private class In(val m: ByteArray) { var i = 12
            fun short(at: Int = -1): Int { val k = if (at >= 0) at else i.also { i += 2 }; return (m[k].toInt() and 255 shl 8) or (m[k + 1].toInt() and 255) }
            fun name(): String { val s = StringBuilder(); var k = i; var back = -1; var hops = 0
                while (true) { val l = m[k].toInt() and 255
                    if (l == 0) { k++; break }
                    if (l >= 192) { if (back < 0) back = k + 2; k = short(k) and 0x3fff; if (++hops > 20) error("loop"); continue }
                    if (s.isNotEmpty()) s.append('.'); s.append(String(m, k + 1, l, Charsets.UTF_8)); k += l + 1 }
                i = if (back >= 0) back else k; return s.toString() }
        }

        /** The answer to question [m], or null when it does not ask for [n]. [alone]: with the question repeated, as plain DNS wants it. */
        fun answer(m: ByteArray, n: String, ip: Inet4Address, alone: Boolean): ByteArray? = try {
            val r = In(m); if (r.short(2) and 0x8000 != 0) null else {
                var type = 0
                repeat(r.short(4)) { val q = r.name(); val t = r.short(); r.short(); if (q.equals(n, true) && (t == 1 || t == 255 || t == 28 && type == 0)) type = t }
                if (type == 0) null else Out().apply {
                    short(if (alone) r.short(0) else 0); short(0x8400); short(if (alone) 1 else 0); short(if (alone && type == 28) 0 else 1); short(0); short(if (alone || type == 28) 0 else 1)
                    if (alone) { name(n); short(type); short(1); if (type != 28) address(n, ip, false) }
                    else if (type == 28) nothingElse(n, true) else { address(n, ip, true); nothingElse(n, true) }
                }.b.toByteArray()
            }
        } catch (_: Exception) { null }

        /** True when [m] gives [n] to another address. */
        fun claimedByOther(m: ByteArray, n: String, ip: Inet4Address): Boolean = try {
            val r = In(m); var other = false
            if (r.short(2) and 0x8000 != 0) {
                repeat(r.short(4)) { r.name(); r.i += 4 }
                repeat(r.short(6) + r.short(8) + r.short(10)) { val q = r.name(); val t = r.short(); r.i += 6; val l = r.short(); if (t == 1 && l == 4 && q.equals(n, true) && !m.copyOfRange(r.i, r.i + 4).contentEquals(ip.address)) other = true; r.i += l }
            }
            other
        } catch (_: Exception) { false }
    }
}
