package dartkamera

import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Scoreboard and settings for any browser in the same network. Every address starts with the access [code]. */
class MonitorServer(private val port: Int, val code: String, private val source: Source) {
    interface Source {
        fun state(): String
        /** The newest camera picture; the same array as before while there is no newer one, null while the camera is off. */
        fun frame(): ByteArray?
        fun speech(id: Int): ByteArray?
        fun page(): ByteArray
        fun settings(): String = "{}"
        /** Changes one setting; false when it is unknown or the value is not allowed. */
        fun change(key: String, value: String): Boolean = false
        /** Does something once, such as starting a game. */
        fun act(what: String): Boolean = false
        /** Returns profiles and completed-leg statistics JSON. */
        fun stats(): String = """{"schemaVersion":1,"profiles":[],"records":[]}"""
        /** Returns full JSON backup (settings + profiles + records). */
        fun exportBackup(): String = stats()
        /** Returns CSV export of completed-leg statistics. */
        fun exportCsv(): String = ""
        /** Validates and imports a JSON backup; returns (ok, responseJson). */
        fun importBackup(json: String, merge: Boolean): Pair<Boolean, String> = false to """{"ok":false,"error":"not supported"}"""
        /** Returns diagnostic log text. */
        fun logText(): String = AppLog.dump()
        /** Records a client-side browser error line. */
        fun clientLog(line: String) { AppLog.log("Browser", line) }
    }

    private val pool = ThreadPoolExecutor(0, 48, 30, TimeUnit.SECONDS, SynchronousQueue())
    /** Open connections and wrong codes of each device in the network. */
    private class Guest { var open = 0; val wrong = HashSet<String>(); var lockedUntil = 0L }
    private val guests = HashMap<java.net.InetAddress, Guest>()

    /** Only devices in the home network, and none may take all the threads. */
    private fun admit(a: java.net.InetAddress): Boolean {
        if (!a.isLoopbackAddress && !a.isSiteLocalAddress && !a.isLinkLocalAddress) return false
        synchronized(guests) {
            if (guests.size > 200) guests.values.removeAll { it.open == 0 && it.lockedUntil < System.nanoTime() }
            val g = guests.getOrPut(a) { Guest() }; if (g.open >= 16) return false
            g.open++; return true
        }
    }

    /** True when the device may go on. Counts different codes, so an old bookmark left open does no harm but guessing gets nowhere. */
    private fun knows(a: java.net.InetAddress, tried: String): Boolean = synchronized(guests) {
        val g = guests.getOrPut(a) { Guest() }; val now = System.nanoTime()
        if (g.lockedUntil != 0L) { if (now - g.lockedUntil < 0) return false; g.lockedUntil = 0; g.wrong.clear() }
        if (tried == code) return true
        g.wrong += tried.take(20)
        if (g.wrong.size > 20) { g.lockedUntil = now + 300_000_000_000L; AppLog.log("Monitor", "Zu viele falsche Codes, Gerät für 5 Minuten gesperrt") }
        false
    }
    private var lastFrame: ByteArray? = null
    private var frameId = 0
    @Volatile private var socket: ServerSocket? = null
    val localPort get() = socket?.localPort ?: port

    fun start() {
        synchronized(activeLock) {
            if (port != 0) activeByPort.remove(port)?.stop()
            val s = ServerSocket().apply { reuseAddress = true; bind(java.net.InetSocketAddress(port)) }
            socket = s
            if (port != 0) activeByPort[port] = this
            AppLog.log("Monitor", "Server gestartet auf Port ${s.localPort}")
            thread(isDaemon = true, name = "monitor") {
                while (!s.isClosed) try {
                    val c = s.accept(); val a = c.inetAddress
                    if (!admit(a)) { c.close(); continue }
                    fun left() = synchronized(guests) { guests[a]?.let { it.open-- } }
                    try { pool.execute { try { c.use(::serve) } catch (e: Throwable) { AppLog.error("HTTP", "serve", e) } finally { left() } } } catch (_: Throwable) { left(); c.close() }
                } catch (_: Exception) { }
            }
        }
    }

    fun stop() {
        synchronized(activeLock) {
            if (port != 0 && activeByPort[port] === this) activeByPort.remove(port)
            runCatching { socket?.close() }; socket = null
        }
        pool.shutdownNow()
        AppLog.log("Monitor", "Server gestoppt (Port $port)")
    }

    companion object {
        private val activeLock = Any()
        private val activeByPort = HashMap<Int, MonitorServer>()
    }

    private fun serve(c: Socket) = try {
        c.soTimeout = 5000
        val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val began = System.nanoTime(); var room = 8192
        fun late(s: Int) { if (System.nanoTime() - began > s * 1_000_000_000L) throw java.io.IOException("too slow") }
        fun next(): String { val b = StringBuilder(); while (true) { val k = r.read(); if (k < 0 || k == 10) return b.toString().trimEnd('\r'); if (--room < 0) throw java.io.IOException("too long"); late(8); b.append(k.toChar()) } }
        val line = next().split(" ")
        var bytes = 0
        while (true) { val h = next(); if (h.isEmpty()) break; if (h.startsWith("content-length:", true)) bytes = h.substringAfter(':').trim().toIntOrNull() ?: 0 }
        val o = c.getOutputStream()
        val rawUrl = line.getOrElse(1) { "" }
        val query = rawUrl.substringAfter('?', "")
        val path = rawUrl.substringBefore('?').trim('/').split("/")
        when {
            !knows(c.inetAddress, path[0]) -> { Thread.sleep(500); reply(o, 404, "text/plain; charset=utf-8", "Bitte die vollständige Adresse aus der App eingeben. / Please enter the full address shown in the app.".toByteArray()) }
            line[0] == "POST" -> {
                val text = if (bytes in 0..5_000_000) CharArray(bytes).let { b -> var n = 0; while (n < bytes) { val k = r.read(b, n, bytes - n); if (k < 0) break; n += k; late(30) }; String(String(b, 0, n).toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) } else ""
                if (path.getOrNull(1) == "import") {
                    val merge = !query.contains("mode=replace")
                    val (ok, body) = source.importBackup(text, merge)
                    AppLog.log("HTTP", "POST /import?merge=$merge -> ${if (ok) 200 else 400}")
                    reply(o, if (ok) 200 else 400, "application/json; charset=utf-8", body.toByteArray())
                } else if (path.getOrNull(1) == "log") {
                    source.clientLog(text)
                    reply(o, 200, "text/plain; charset=utf-8", "ok".toByteArray())
                } else {
                    val op = path.getOrNull(1)
                    val target = path.getOrElse(2) { "" }
                    val done = when (op) { "set" -> source.change(target, text); "do" -> source.act(target); else -> false }
                    if (!done) AppLog.log("HTTP", "POST /$op/$target -> 400 (bodyLen=${text.length})")
                    if (done) reply(o, 200, "application/json; charset=utf-8", source.settings().toByteArray()) else reply(o, 400, "text/plain", "rejected: $op/$target".toByteArray())
                }
            }
            line[0] != "GET" -> reply(o, 405, "text/plain", ByteArray(0))
            path.size == 1 -> reply(o, 200, "text/html; charset=utf-8", source.page())
            path[1] == "state" -> reply(o, 200, "application/json; charset=utf-8", source.state().toByteArray())
            path[1] == "settings" -> reply(o, 200, "application/json; charset=utf-8", source.settings().toByteArray())
            path[1] == "stats" -> reply(o, 200, "application/json; charset=utf-8", source.stats().toByteArray())
            path[1] == "log" -> reply(o, 200, "text/plain; charset=utf-8", source.logText().toByteArray(), "attachment; filename=\"zyklop-darts-log.txt\"")
            path[1] == "export" -> reply(o, 200, "application/json; charset=utf-8", source.exportBackup().toByteArray(), "attachment; filename=\"zyklop-darts-backup.json\"")
            path[1] == "export.csv" -> reply(o, 200, "text/csv; charset=utf-8", source.exportCsv().toByteArray(), "attachment; filename=\"zyklop-darts-stats.csv\"")
            path[1] == "say" -> source.speech(path.getOrNull(2)?.toIntOrNull() ?: -1).let { if (it == null) reply(o, 404, "text/plain", ByteArray(0)) else reply(o, 200, "audio/wav", it) }
            path[1] == "frame" -> frame(o, query.substringAfter("have=", "").toIntOrNull())
            else -> reply(o, 404, "text/plain", ByteArray(0))
        }
    } catch (_: java.io.IOException) { // the browser went away or opened a connection in advance
    } catch (e: Exception) { if (socket != null) AppLog.error("HTTP", "serve", e); Unit }

    private fun reply(o: OutputStream, status: Int, type: String, body: ByteArray, disposition: String? = null, more: String = "") {
        val disp = if (disposition != null) "Content-Disposition: $disposition\r\n" else ""
        o.write("HTTP/1.1 $status ${if (status < 300) "OK" else "Error"}\r\nContent-Type: $type\r\n$disp${more}Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        o.write(body); o.flush()
    }

    /** One picture per request, so any number of browsers can watch and none loses the picture for good. */
    private fun frame(o: OutputStream, have: Int?) {
        val (f, id) = synchronized(this) { source.frame().also { if (it != null && it !== lastFrame) { lastFrame = it; frameId++ } } to frameId }
        when {
            f == null -> reply(o, 503, "text/plain", ByteArray(0))
            id == have -> reply(o, 204, "image/jpeg", ByteArray(0))
            else -> reply(o, 200, "image/jpeg", f, more = "X-Frame: $id\r\n")
        }
    }
}

object Json {
    fun str(s: String) = buildString {
        append('"')
        for (c in s) when { c == '"' || c == '\\' -> append('\\').append(c); c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c) }
        append('"')
    }

    fun state(g: Game?, unsure: Set<Int>, status: String, sayId: Int, lang: String = "de", pageVersion: Int = 0, hasSaved: Boolean = false, savedSummary: String = "", cfg: Int = 0, alert: Boolean = false): String {
        if (g == null) return """{"lang":"$lang","page":$pageVersion,"cfg":$cfg,"hasSaved":$hasSaved,"savedSummary":${str(savedSummary)},"status":${str(status)},"say":$sayId,"players":[],"darts":[]}"""
        val players = g.names.indices.joinToString(",") {
            val extra = when (g.mode) {
                GameMode.X01 -> ""
                GameMode.CLOCK -> ""","target":${g.clockTarget(it)},"targetLabel":${str(g.clockTargetLabel(it))},"progress":${g.clockProgress(it)}"""
                GameMode.CRICKET -> ""","points":${g.cricketPoints(it)},"marks":[${g.cricketMarks(it).joinToString(",")}]"""
            }
            """{"name":${str(g.names[it])},"profileId":${g.profileIds.getOrNull(it)?.let(::str) ?: "null"},"rest":${g.rest(it)},"sets":${g.setsWon(it)},"legs":${g.legsWon(it)},"avg":${"%.1f".format(java.util.Locale.ROOT, g.average(it))},"active":${it == g.player}$extra}"""
        }
        val darts = g.turn.darts.withIndex().joinToString(",") { (i, d) ->
            """{"label":${str(d.label)},"unsure":${i in unsure}${d.pos?.let { ",\"x\":%.1f,\"y\":%.1f".format(java.util.Locale.ROOT, it.x, it.y) } ?: ""}}""" }
        val history = g.completedSets.joinToString(",") { "[${it.joinToString(",")}]" }
        return """{"lang":"$lang","page":$pageVersion,"cfg":$cfg,"hasSaved":$hasSaved,"savedSummary":${str(savedSummary)},"status":${str(status)},"alert":$alert,"turn":${str(g.turnId)},"say":$sayId,"mode":${str(g.mode.id)},"start":${g.start},"doubleOut":${g.doubleOut},"legsToWin":${g.legsToWin},"setsToWin":${g.setsToWin},"setNumber":${g.setNumber},"legNumber":${g.legNumber},"setHistory":[$history],"players":[$players],"darts":[$darts],"sum":${g.turnScore},"bust":${g.isBust},"legWinner":${g.legWinner?.let { str(g.names[it]) }},"setWinner":${g.setWinner?.let { str(g.names[it]) }},"winner":${g.winner?.let { str(g.names[it]) }},"checkout":${str(g.checkout?.joinToString(" ") { it.label } ?: "")}}"""
    }
}
