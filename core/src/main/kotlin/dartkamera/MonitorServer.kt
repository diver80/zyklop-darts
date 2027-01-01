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
        /** A browser without the code asks to be let in; answered with [Pairing.allowed]. */
        fun pairing(p: Pairing) {}
    }

    /** One browser that wants to connect. Both screens show [number], so that nobody lets in a stranger by mistake. */
    class Pairing internal constructor(val device: String, val from: java.net.InetAddress) {
        internal val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val number = 10 + random.nextInt(90)
        private val began = System.nanoTime(); @Volatile internal var asked = began
        @Volatile var allowed: Boolean? = null
        /** Answered, too old, or the browser page was closed. */
        val over get() = allowed != null || System.nanoTime().let { it - began > 90_000_000_000L || it - asked > 8_000_000_000L }
    }
    private var pairing: Pairing? = null
    private var refused = HashMap<java.net.InetAddress, Long>()

    private fun device(agent: String) = listOf("Android" to "Android", "iPhone" to "iPhone", "iPad" to "iPad", "Windows" to "Windows", "Mac OS" to "Mac", "CrOS" to "Chromebook", "Linux" to "Linux").firstOrNull { it.first in agent }?.second ?: "Browser"

    /** Only when called by address or by a name of the home network, so that no page from the internet can ask under its own name. */
    private fun local(host: String) = host.substringBeforeLast(':').let { it == "localhost" || it.endsWith(".local", true) || Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(it) }

    private fun pair(o: OutputStream, post: Boolean, a: java.net.InetAddress, token: String?, agent: String) {
        val json = synchronized(guests) {
            val p = pairing
            if (post) {
                val now = System.nanoTime()
                if (p != null && p.over && p.allowed != true && p.allowed != null) { refused[p.from] = now; pairing = null }
                refused.values.removeAll { now - it > 30_000_000_000L }
                if (a in refused) """{"state":"no"}""" else if (pairing?.over == false && p?.from != a) """{"state":"busy"}"""
                else Pairing(device(agent), a).let { pairing?.allowed = pairing?.allowed ?: false; pairing = it; source.pairing(it); """{"state":"wait","token":"${it.token}","number":${it.number}}""" }
            } else if (p == null || token != p.token || p.from != a) """{"state":"late"}"""
            else when { p.allowed == true -> """{"state":"ok","code":"$code"}""".also { pairing = null }; p.allowed == false -> """{"state":"no"}"""; p.over -> """{"state":"late"}"""; else -> """{"state":"wait"}""".also { p.asked = System.nanoTime() } }
        }
        reply(o, 200, "application/json; charset=utf-8", json.toByteArray())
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
        private val random = java.security.SecureRandom()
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
        var bytes = 0; var host = ""; var agent = ""
        while (true) { val h = next(); if (h.isEmpty()) break; if (h.startsWith("host:", true)) host = h.substringAfter(':').trim(); if (h.startsWith("user-agent:", true)) agent = h.substringAfter(':'); if (h.startsWith("content-length:", true)) bytes = h.substringAfter(':').trim().toIntOrNull() ?: 0 }
        val o = c.getOutputStream()
        val rawUrl = line.getOrElse(1) { "" }
        val query = rawUrl.substringAfter('?', "")
        val path = rawUrl.substringBefore('?').trim('/').split("/")
        when {
            path[0].isEmpty() && line[0] == "GET" -> reply(o, 200, "text/html; charset=utf-8", PAIR_PAGE.toByteArray())
            path[0] == "pair" -> if (local(host)) pair(o, line[0] == "POST", c.inetAddress, path.getOrNull(1), agent) else reply(o, 403, "text/plain", ByteArray(0))
            path[0] == "favicon.ico" -> reply(o, 404, "text/plain", ByteArray(0))
            !knows(c.inetAddress, path[0]) -> { Thread.sleep(500); reply(o, 404, "text/plain; charset=utf-8", "Diese Adresse passt nicht mehr. Bitte nur den Teil vor dem letzten Schrägstrich öffnen und am Handy erlauben. / This address is no longer valid. Please open only the part before the last slash and allow it on the phone.".toByteArray()) }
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

/** Shown without a code: asks the phone to let this browser in. Later the code is known here and the page goes on by itself. */
private val PAIR_PAGE = """<!doctype html><html lang="de"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Zyklop Darts</title>
<style>:root{color-scheme:light dark;--bg:#f2f2f7;--ink:#000;--dim:#66666b;--go:#1f7a35;--on:#fff}@media(prefers-color-scheme:dark){:root{--bg:#000;--ink:#fff;--dim:#a1a1a8;--go:#30d158;--on:#000}}
body{margin:0;min-height:100vh;display:grid;place-content:center;justify-items:center;gap:18px;padding:24px;box-sizing:border-box;text-align:center;background:var(--bg);color:var(--ink);font-family:-apple-system,BlinkMacSystemFont,Inter,"Segoe UI",Roboto,sans-serif}
h1{margin:0;font-size:30px;letter-spacing:-.02em}#n{font-size:120px;line-height:1;font-weight:700;color:var(--go);font-variant-numeric:tabular-nums}p{margin:0;max-width:30em;font-size:19px;line-height:1.5;color:var(--dim);text-wrap:balance}
button{font:600 17px/1 inherit;font-family:inherit;padding:15px 26px;border:0;border-radius:99px;background:var(--go);color:var(--on);cursor:pointer}[hidden]{display:none}</style>
<h1>Zyklop Darts</h1><div id="n" hidden></div><p id="t" role="status"></p><button id="b" hidden></button>
<script>
const g=i=>document.getElementById(i),de=navigator.language.startsWith('de'),T=(d,e)=>de?d:e;document.documentElement.lang=de?'de':'en';let run=0;
const say=(t,n,again)=>{g('t').textContent=t;g('n').hidden=!n;g('n').textContent=n||'';g('b').hidden=!again};g('b').textContent=T('Noch einmal','Try again');
const get=(u,o)=>fetch(u,{cache:'no-store',signal:AbortSignal.timeout(5000),...o});const enter=c=>{try{localStorage.code=c}catch{}location.replace('/'+c)};
async function start(){const me=++run;say(T('Verbinde mit dem Handy …','Connecting to the phone …'));
 let c='';try{c=localStorage.code||''}catch{}
 try{if(/^\d{6}${'$'}/.test(c)){if((await get('/'+c+'/state')).ok)return enter(c);try{delete localStorage.code}catch{}}
 const r=await(await get('/pair',{method:'POST'})).json();if(r.state==='busy')return say(T('Am Handy wartet gerade ein anderes Gerät. Bitte gleich noch einmal versuchen.','Another device is waiting on the phone. Please try again in a moment.'),'',true);
 if(r.state!=='wait')return say(T('Das Handy hat abgelehnt. Nach 30 Sekunden kannst du es noch einmal versuchen.','The phone refused. You can try again after 30 seconds.'),'',true);
 say(T('Zeigt das Handy dieselbe Zahl? Dann tippe dort auf „Erlauben“.','Does the phone show the same number? Then tap “Allow” there.'),String(r.number));let bad=0;
 while(me===run){await new Promise(f=>setTimeout(f,700));let s;try{s=await(await get('/pair/'+r.token)).json();bad=0}catch{if(++bad>5)throw 0;continue}
  if(s.state==='ok')return enter(s.code);if(s.state!=='wait')return say(s.state==='no'?T('Das Handy hat abgelehnt.','The phone refused.'):T('Die Anfrage ist abgelaufen.','The request has expired.'),'',true)}
 }catch{say(T('Das Handy antwortet nicht. Ist die App geöffnet?','The phone does not answer. Is the app open?'),'',true)}}
g('b').onclick=start;const visible=()=>{if(!document.hidden&&!document.prerendering&&!run)start()};document.addEventListener('visibilitychange',visible);document.addEventListener('prerenderingchange',visible);visible();
</script>"""
