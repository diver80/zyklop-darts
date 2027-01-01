package dartkamera.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.*
import dartkamera.*
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AssetNet(ctx: Context, name: String) : Net {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(ctx.assets.open(name).use { it.readBytes() }, OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
    override fun run(input: FloatArray, size: Int): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, (input.size / size / size).toLong(), size.toLong(), size.toLong())).use { t ->
            session.run(mapOf(session.inputNames.first() to t)).use { r -> val b = (r[0] as OnnxTensor).floatBuffer; FloatArray(b.remaining()).also { b.get(it) } }
        }
}

/** Connects camera, recognition, game, voice and monitor. Game state is only touched on the main thread. */
class Controller(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val busy = AtomicBoolean(false)
    private var eye: Eye? = null
    private var lastLook = 0L
    private val speaker = Speaker(ctx)

    var game by mutableStateOf<Game?>(null); private set
    var version by mutableIntStateOf(0); private set
    var unsure by mutableStateOf(emptySet<Int>()); private set
    var status by mutableStateOf("…"); private set
    var calibration by mutableStateOf<Calibration?>(null); private set
    var frame by mutableStateOf<Bitmap?>(null); private set
    var lookMs by mutableLongStateOf(0); private set
    var monitorUrl by mutableStateOf<String?>(null); private set
    var names by mutableStateOf((prefs.getString("names", null) ?: if (java.util.Locale.getDefault().language == "de") "Spieler 1" else "Player 1").split("\n")); private set
    var start by mutableIntStateOf(prefs.getInt("start", 501))
    var doubleOut by mutableStateOf(prefs.getBoolean("doubleOut", true))
    var english by mutableStateOf(prefs.getBoolean("english", false))
    var uiEnglish by mutableStateOf(prefs.getBoolean("uiEnglish", java.util.Locale.getDefault().language != "de")); private set
    var calibrating by mutableStateOf(false); private set
    var manual by mutableStateOf(false); private set
    private var vision: Vision? = null
    var voice by mutableStateOf(prefs.getBoolean("voice", true))
    private var server: MonitorServer? = null
    @Volatile private var stateJson = Json.state(null, emptySet(), "", 0)
    @Volatile private var latest: Bitmap? = null

    init {
        worker.execute {
            try {
                val v = Vision(Nets(AssetNet(ctx, "crossings.onnx"), AssetNet(ctx, "orientation.onnx"), AssetNet(ctx, "darts.onnx"), AssetNet(ctx, "tip.onnx")))
                vision = v; eye = Eye(v)
                main.post { showStatus(t("Suche die Scheibe …", "Looking for the board …")) }
            } catch (e: Throwable) { Log.e("Zyklop", "load", e); main.post { showStatus(t("Erkennung konnte nicht geladen werden", "Detection could not be loaded") + ": ${e.message}") } }
        }
    }

    private fun showStatus(s: String) { if (s != status) { status = s; publish() } }
    private fun publish() { version++; stateJson = Json.state(game, unsure, status, speaker.lastId, if (uiEnglish) "en" else "de") }

    fun t(de: String, en: String) = if (uiEnglish) en else de

    fun changeLanguage(en: Boolean) {
        uiEnglish = en; english = en
        names = names.map { n -> Regex("(?:Spieler|Player) (\\d+)").matchEntire(n)?.let { t("Spieler", "Player") + " " + it.groupValues[1] } ?: n }
        save()
    }
    private fun say(s: String) { speaker.say(s, voice, english); publish() }

    fun setPlayers(n: List<String>) { names = n }

    fun save() = prefs.edit().putString("names", names.joinToString("\n")).putInt("start", start).putBoolean("doubleOut", doubleOut)
        .putBoolean("english", english).putBoolean("uiEnglish", uiEnglish).putBoolean("voice", voice).apply()

    fun startGame() {
        names = names.mapIndexed { i, n -> n.trim().ifEmpty { t("Spieler", "Player") + " ${i + 1}" } }; save()
        val rematch = game != null
        game = Game(names, start, doubleOut); unsure = emptySet()
        if (rematch) worker.execute { eye?.turnEnded() } else applyCalibration()
        say("Game on!")
    }

    fun quit() { game = null; unsure = emptySet(); publish() }

    private fun applyCalibration() {
        val c = calibration
        if (manual && c != null) worker.execute { eye?.adopt(c) }
        else {
            calibration = null; manual = false
            showStatus(t("Alle Darts herausziehen", "Pull all darts"))
            worker.execute { eye?.recalibrate() }
        }
    }

    fun openCalibration() { calibrating = true; if (!manual) calibration = null }
    fun closeCalibration() { calibrating = false; if (game != null) applyCalibration() }
    fun autoCalibration() { manual = false; calibration = null }

    /** Freezes the current position for hand adjustment; without a detected board a circle is offered. */
    fun manualCalibration() {
        val b = frame ?: return; manual = true
        if (calibration == null) calibration = Calibration.circle(b.width / 2.0, b.height / 2.0, minOf(b.width, b.height) * 0.35)
    }
    fun turn20(segments: Int) { val c = calibration ?: return; manual = true; calibration = c.turned(segments) }
    fun moveHandle(i: Int, dx: Double, dy: Double) {
        val h = calibration?.handles ?: return
        Calibration.fromHandles(h.mapIndexed { k, p -> if (k == i) Pt(p.x + dx, p.y + dy) else p })?.let { calibration = it }
    }

    private fun calibrationLook(b: Bitmap) {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val c = vision?.calibrate(Img(b.width, b.height, px))
        main.post { if (calibrating && !manual) calibration = c }
    }

    /** Camera thread: shows the picture and starts a look when the previous one is finished. */
    fun onFrame(b: Bitmap) {
        latest = b; main.post { frame = b }
        val now = SystemClock.elapsedRealtime()
        val align = calibrating
        if ((if (align) manual else game == null) || now - lastLook < (if (align) 400 else 180) || !busy.compareAndSet(false, true)) return
        lastLook = now
        worker.execute {
            try {
                if (align) { calibrationLook(b); return@execute }
                val e = eye ?: return@execute
                val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                val t = SystemClock.elapsedRealtime(); val s = e.look(Img(b.width, b.height, px)); val ms = SystemClock.elapsedRealtime() - t
                if (s !is Sight.Calm && s !is Sight.Moving) Log.i("Zyklop", "$s $ms ms")
                main.post { if (!calibrating && game != null) { lookMs = ms; calibration = e.calibration; onSight(s) } }
            } catch (x: Throwable) { Log.e("Zyklop", "look", x); main.post { showStatus(t("Fehler bei der Erkennung", "Detection error") + ": ${x.message}") } }
            finally { busy.set(false) }
        }
    }

    private fun onSight(s: Sight) {
        val g = game ?: return
        when (s) {
            Sight.NoBoard -> showStatus(t("Keine Scheibe gefunden", "No board found"))
            Sight.Calibrated -> showStatus(t("Bereit", "Ready"))
            Sight.Moving -> showStatus(t("Bewegung …", "Movement …"))
            Sight.Calm -> showStatus(if (g.winner != null) t("Spiel beendet", "Game over") else if (g.turnDone) t("Darts herausziehen", "Pull your darts") else t("Bereit", "Ready"))
            is Sight.Darts -> s.darts.forEach { d -> add(Board.score(d.board), d.sure) }
            Sight.Cleared -> if (g.winner == null && g.turn.darts.isNotEmpty()) advance()
        }
    }

    fun add(h: Hit, sure: Boolean = true) {
        val g = game ?: return
        if (!g.add(h)) return
        if (!sure) unsure = unsure + (g.turn.darts.size - 1)
        call()
    }

    private fun call() {
        val g = game!!
        when {
            g.winner != null -> say(if (english) "Game shot, ${g.names[g.winner!!]}!" else "Spiel gewonnen, ${g.names[g.winner!!]}!")
            g.isBust -> say(if (english) "No score" else "Überworfen")
            g.turn.darts.size == 3 -> say(if (g.turnScore == 180 && english) "One hundred and eighty!" else if (g.turnScore == 180) "Hundertachtzig!" else "${g.turnScore}")
            else -> publish()
        }
    }

    private fun advance() {
        val g = game ?: return
        g.next(); unsure = emptySet(); publish()
        val r = g.rest(g.player)
        if (g.checkout != null) say(if (english) "${g.names[g.player]}, you require $r" else "${g.names[g.player]}, $r Rest")
    }

    /** "Weiter" pressed: darts still in the board belong to the finished turn. */
    fun next() { if (game?.winner != null) return; worker.execute { eye?.turnEnded() }; advance() }

    fun replace(i: Int, h: Hit) { game?.replace(i, h); unsure = unsure - i; call() }
    fun remove(i: Int) { game?.remove(i); unsure = unsure.filter { it != i }.map { if (it > i) it - 1 else it }.toSet(); publish() }
    fun undo() { game?.undo(); unsure = emptySet(); publish() }

    fun savePhoto(): Boolean = try {
        val b = latest!!
        val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "dart-${System.currentTimeMillis()}.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Zyklop") })!!
        ctx.contentResolver.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    } catch (e: Exception) { Log.e("Zyklop", "photo", e); false }

    fun toggleMonitor() {
        if (server != null) { stopMonitor(); return }
        val ip = address() ?: run { monitorUrl = t("Kein WLAN gefunden", "No Wi-Fi found"); return }
        val code = (100000 + java.security.SecureRandom().nextInt(900000)).toString()
        val page = ctx.assets.open("monitor.html").use { it.readBytes() }
        try {
            server = MonitorServer(8080, code, object : MonitorServer.Source {
                override fun state() = stateJson
                override fun page() = page
                override fun speech(id: Int) = speaker.wav(id)
                override fun frame(): ByteArray? {
                    val b = latest ?: return null; val k = 960f / maxOf(b.width, b.height)
                    val s = Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
                    return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
                }
            }).also { it.start() }
            monitorUrl = "http://$ip:8080/$code"
        } catch (e: Exception) { server = null; monitorUrl = t("Monitor konnte nicht starten", "Monitor could not start") + ": ${e.message}" }
    }

    private fun stopMonitor() { server?.stop(); server = null; monitorUrl = null }

    private fun address(): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }?.address?.hostAddress
    }

    fun close() { stopMonitor(); speaker.close(); worker.shutdown() }
}
