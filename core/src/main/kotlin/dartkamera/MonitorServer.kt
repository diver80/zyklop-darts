package dartkamera

import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Read-only scoreboard for any browser in the same network. Every address starts with the access [code]. */
class MonitorServer(private val port: Int, val code: String, private val source: Source) {
    interface Source {
        fun state(): String
        fun frame(): ByteArray?
        fun speech(id: Int): ByteArray?
        fun page(): ByteArray
    }

    private val pool = Executors.newFixedThreadPool(12)
    @Volatile private var socket: ServerSocket? = null
    val localPort get() = socket?.localPort ?: port

    fun start() {
        val s = ServerSocket(port); socket = s
        thread(isDaemon = true, name = "monitor") {
            while (!s.isClosed) try { val c = s.accept(); pool.execute { c.use(::serve) } } catch (_: Exception) { }
        }
    }

    fun stop() { runCatching { socket?.close() }; socket = null; pool.shutdownNow() }

    private fun serve(c: Socket) = try {
        c.soTimeout = 5000
        val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val line = (r.readLine() ?: "").split(" ")
        while (!r.readLine().isNullOrEmpty()) Unit
        val o = c.getOutputStream()
        val path = line.getOrElse(1) { "" }.substringBefore('?').trim('/').split("/")
        when {
            line[0] != "GET" -> reply(o, 405, "text/plain", ByteArray(0))
            path[0] != code -> { Thread.sleep(500); reply(o, 404, "text/plain; charset=utf-8", "Bitte die vollständige Adresse aus der App eingeben. / Please enter the full address shown in the app.".toByteArray()) }
            path.size == 1 -> reply(o, 200, "text/html; charset=utf-8", source.page())
            path[1] == "state" -> reply(o, 200, "application/json; charset=utf-8", source.state().toByteArray())
            path[1] == "say" -> source.speech(path.getOrNull(2)?.toIntOrNull() ?: -1).let { if (it == null) reply(o, 404, "text/plain", ByteArray(0)) else reply(o, 200, "audio/wav", it) }
            path[1] == "video" -> video(o)
            else -> reply(o, 404, "text/plain", ByteArray(0))
        }
    } catch (_: Exception) { }

    private fun reply(o: OutputStream, status: Int, type: String, body: ByteArray) {
        o.write("HTTP/1.1 $status OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        o.write(body); o.flush()
    }

    private fun video(o: OutputStream) {
        o.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=f\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        while (socket != null) {
            val f = source.frame()
            if (f != null) { o.write("--f\r\nContent-Type: image/jpeg\r\nContent-Length: ${f.size}\r\n\r\n".toByteArray()); o.write(f); o.write("\r\n".toByteArray()); o.flush() }
            Thread.sleep(150)
        }
    }
}

object Json {
    fun str(s: String) = buildString {
        append('"')
        for (c in s) when { c == '"' || c == '\\' -> append('\\').append(c); c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c) }
        append('"')
    }

    fun state(g: Game?, unsure: Set<Int>, status: String, sayId: Int, lang: String = "de"): String {
        if (g == null) return """{"lang":"$lang","status":${str(status)},"say":$sayId,"players":[],"darts":[]}"""
        val players = g.names.indices.joinToString(",") { """{"name":${str(g.names[it])},"rest":${g.rest(it)},"avg":${"%.1f".format(java.util.Locale.ROOT, g.average(it))},"active":${it == g.player}}""" }
        val darts = g.turn.darts.withIndex().joinToString(",") { (i, d) ->
            """{"label":${str(d.label)},"unsure":${i in unsure}${d.pos?.let { ",\"x\":%.1f,\"y\":%.1f".format(java.util.Locale.ROOT, it.x, it.y) } ?: ""}}""" }
        return """{"lang":"$lang","status":${str(status)},"say":$sayId,"players":[$players],"darts":[$darts],"sum":${g.turnScore},"bust":${g.isBust},"winner":${g.winner?.let { str(g.names[it]) }},"checkout":${str(g.checkout?.joinToString(" ") { it.label } ?: "")}}"""
    }
}
