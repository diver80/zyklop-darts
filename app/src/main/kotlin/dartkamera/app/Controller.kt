package dartkamera.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.*
import dartkamera.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AssetNet(ctx: Context, private val name: String) : Net {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(ctx.assets.open(name).use { it.readBytes() }, OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
    override fun run(input: FloatArray, size: Int): FloatArray { val t = SystemClock.elapsedRealtime(); return infer(input, size).also { Log.d("Zyklop", "$name ${SystemClock.elapsedRealtime() - t} ms") } }
    private fun infer(input: FloatArray, size: Int): FloatArray =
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
    var calls by mutableStateOf(Call.entries.filter { prefs.getBoolean("call.${it.id}", it.usual) }.toSet())
    var rate by mutableFloatStateOf(prefs.getFloat("rate", 1f))
    var light by mutableStateOf(prefs.getBoolean("light", false))
    var hasLight by mutableStateOf(false)
    /** Part of the camera picture to look at; null for all of it. */
    @Volatile var region: Rect? = null; private set
    private var shown: Crop? = null
    /** Called with the middle of the board when the camera should focus and expose for it. */
    var onBoard: ((Pt) -> Unit)? = null
    @Volatile private var focused = false
    private var wholeCalibration: Calibration? = null
    private var misses = 0
    @Volatile private var pause = 60L
    @Volatile private var calm = 0
    /** Time between two pictures: short while something moves, longer while nothing happens, so the phone stays cool. */
    val frameGap get() = if (calibrating) 110L else if (game == null || calm >= 6) 220L else 110L
    /** Test aid: pictures of each throw are kept here for training. */
    var recordTo: File? = null
    private var moved = false
    private var lastKept: Sight? = null
    private var server: MonitorServer? = null
    @Volatile private var stateJson = Json.state(null, emptySet(), "", 0)
    @Volatile private var latest: Bitmap? = null

    init {
        worker.execute {
            try {
                val v = Vision(Nets(AssetNet(ctx, "crossings.onnx"), AssetNet(ctx, "orientation.onnx"), AssetNet(ctx, "darts.onnx"), AssetNet(ctx, "tip.onnx"), AssetNet(ctx, "darts640.onnx")))
                vision = v; eye = Eye(v)
                main.post { showStatus(t("Suche die Scheibe …", "Looking for the board …")) }
            } catch (e: Throwable) { Log.e("Zyklop", "load", e); main.post { showStatus(t("Erkennung konnte nicht geladen werden", "Detection could not be loaded") + ": ${e.message}") } }
        }
    }

    private fun showStatus(s: String) { if (s != status) { status = s; publish() } }
    /** Goes on with the game that was running when the app was closed. */
    fun restore(text: String? = prefs.getString("game", null)) {
        val g = text?.let { Game.load(it) } ?: return
        if (g.winner == null) { game = g; applyCalibration() }
    }

    private fun publish() {
        val now = game?.save(); if (now != prefs.getString("game", null)) prefs.edit().putString("game", now).apply()
        version++; stateJson = Json.state(game, unsure, status, speaker.lastId, if (uiEnglish) "en" else "de")
    }

    fun t(de: String, en: String) = if (uiEnglish) en else de

    fun changeLanguage(en: Boolean) {
        uiEnglish = en; english = en
        names = names.map { n -> Regex("(?:Spieler|Player) (\\d+)").matchEntire(n)?.let { t("Spieler", "Player") + " " + it.groupValues[1] } ?: n }
        save()
    }
    private fun say(s: String) { if (s.isNotEmpty()) speaker.say(s, voice, english, rate); publish() }

    /** Player 1 gets the first name out of an account such as anna.berg@example.com. */
    fun nameFromAccount(account: String) {
        val n = firstName(account); if (n.isEmpty()) return
        names = listOf(n) + names.drop(1); save()
    }

    fun setPlayers(n: List<String>) { names = n }

    fun save() = prefs.edit().putString("names", names.joinToString("\n")).putInt("start", start).putBoolean("doubleOut", doubleOut)
        .putBoolean("english", english).putBoolean("uiEnglish", uiEnglish).putBoolean("voice", voice).putBoolean("light", light).putFloat("rate", rate)
        .also { e -> Call.entries.forEach { e.putBoolean("call.${it.id}", it in calls) } }.apply()

    fun startGame() {
        names = names.mapIndexed { i, n -> n.trim().ifEmpty { t("Spieler", "Player") + " ${i + 1}" } }; save()
        val rematch = game != null
        game = Game(names, start, doubleOut); unsure = emptySet()
        if (rematch) worker.execute { eye?.turnEnded() } else applyCalibration()
        say(caller.start(names))
    }

    private fun settings() = Settings(names, start, doubleOut, calls, english, uiEnglish, voice, rate, light, hasLight, game?.let { it.winner == null } == true)

    private fun apply(s: Settings) {
        names = s.names; start = s.start; doubleOut = s.doubleOut; calls = s.calls; voice = s.voice; rate = s.rate; light = s.light; english = s.english
        if (s.uiEnglish != uiEnglish) changeLanguage(s.uiEnglish) else save()
        publish()
    }

    /** Runs [f] on the main thread and waits for it; for the server threads. */
    private fun <T> onMain(f: () -> T): T = java.util.concurrent.FutureTask(f).also { main.post(it) }.get(3, java.util.concurrent.TimeUnit.SECONDS)

    /** A dart typed in the browser; an empty text deletes it. */
    private fun correct(which: String, text: String): Boolean {
        val i = which.toIntOrNull() ?: return false; val n = game?.turn?.darts?.size ?: return false
        if (i !in 0..2 || i > n || game?.winner != null && i >= n) return false
        if (text.isEmpty()) { if (i < n) remove(i); return i < n }
        replace(i, Hit.parse(text) ?: return false); return true
    }

    private fun act(what: String): Boolean {
        when (what) {
            "game" -> { if (calibrating) closeCalibration(); startGame() }
            "board" -> { if (game == null || calibrating) return false; manual = false; applyCalibration() }
            "test" -> speaker.say(if (english) "Triple 20, total 100" else "Triple 20, zusammen 100", voice, english, rate).also { publish() }
            "next" -> { if (game == null) return false; next() }
            "miss" -> { if (game?.turnDone != false) return false; add(Hit.MISS) }
            "undo" -> { if (game == null) return false; undo() }
            else -> return false
        }
        return true
    }

    fun quit() { game = null; unsure = emptySet(); publish() }

    private fun applyCalibration() {
        val c = calibration
        if (manual && c != null) {
            // Set by hand on the whole picture; the game then looks at the part around the board.
            val here = shown; val near = here?.closer(c); val moved = near?.let { here.move(c, it) }
            wholeCalibration = c; val use = if (moved != null) moved else c
            region = if (moved != null) near.region else null
            here?.let { onBoard?.invoke(it.middle(c)) }
            worker.execute { Thread.sleep(SETTLE); eye?.adopt(use) }
        }
        else {
            calibration = null; manual = false; region = null; focused = false
            showStatus(t("Alle Darts herausziehen", "Pull all darts"))
            worker.execute { eye?.recalibrate() }
        }
    }

    /** The camera was closed meanwhile and has forgotten focus and exposure. */
    fun cameraRestarted() {
        if (game == null || calibrating) return
        val here = shown; val c = calibration
        if (!manual) applyCalibration() else if (here != null && c != null) main.postDelayed({ onBoard?.invoke(here.middle(c)) }, 1000)
    }

    fun openCalibration() { calibrating = true; region = null; calibration = if (manual) wholeCalibration else null }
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
    fun onFrame(b: Bitmap, crop: Crop = Crop(null, 1.0, b.width, b.height)) {
        latest = b; main.post { frame = b; shown = crop }
        val now = SystemClock.elapsedRealtime()
        val align = calibrating
        if ((if (align) manual else game == null) || now - lastLook < (if (align) 400 else pause) || !busy.compareAndSet(false, true)) return
        lastLook = now
        worker.execute {
            try {
                if (align) { calibrationLook(b); return@execute }
                val e = eye ?: return@execute
                if (crop.region != region) return@execute
                val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                val t = SystemClock.elapsedRealtime(); val s = e.look(Img(b.width, b.height, px)); val ms = SystemClock.elapsedRealtime() - t
                Log.i("Zyklop", "${s.javaClass.simpleName} $ms ms")
                calm = if (s is Sight.Calm || s is Sight.Occupied) calm + 1 else 0
                pause = if (s is Sight.NoBoard) 1000 else 60 // searching without a board only drains the battery
                misses = if (s is Sight.NoBoard) misses + 1 else 0
                val cal = e.calibration
                if ((s is Sight.Calibrated || s is Sight.Occupied && (crop.region == null || !focused)) && cal != null && !manual) {
                    val near = if (crop.region == null) crop.closer(cal) else null
                    val focus = !focused
                    if (focus) { focused = true; val m = crop.middle(cal); main.post { onBoard?.invoke(m) } }
                    if (focus || near != null || !crop.holds(cal)) {
                        region = near?.region ?: crop.region.takeIf { crop.holds(cal) }
                        e.recalibrate(); if (focus) Thread.sleep(SETTLE) // the picture changes while the camera adjusts
                        return@execute
                    }
                }
                if (misses >= 4 && crop.region != null && !manual) { region = null; e.recalibrate() }
                record(b, s)
                main.post { if (!calibrating && game != null) { lookMs = ms; calibration = e.calibration; onSight(s) } }
            } catch (x: Throwable) { Log.e("Zyklop", "look", x); main.post { showStatus(t("Fehler bei der Erkennung", "Detection error") + ": ${x.message}") } }
            finally { busy.set(false) }
        }
    }

    private fun record(b: Bitmap, s: Sight) {
        val dir = recordTo ?: return
        if (s is Sight.Moving) { moved = true; return }
        if ((s is Sight.Calm || s is Sight.Occupied) && !moved && s == lastKept) return
        lastKept = s
        moved = false; dir.mkdirs()
        val what = if (s is Sight.Darts) s.darts.joinToString("-", "Darts-") { Board.score(it.board).label + "@%.2f".format(java.util.Locale.ROOT, it.conf) } else s.toString()
        File(dir, "${System.currentTimeMillis()}-$what.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun onSight(s: Sight) {
        val g = game ?: return
        when (s) {
            Sight.NoBoard -> showStatus(t("Keine Scheibe gefunden", "No board found"))
            Sight.Occupied -> showStatus(t("Alle Darts herausziehen", "Pull all darts"))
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

    private val caller get() = Caller(calls, english)

    /** Calls dart [i] of the turn and, after the third one, the sum. */
    private fun call(i: Int = (game?.turn?.darts?.size ?: 0) - 1) = say(caller.dart(game!!, i))

    private fun advance() {
        val g = game ?: return
        g.next(); unsure = emptySet(); publish()
        say(caller.turn(g))
    }

    /** "Weiter" pressed: darts still in the board belong to the finished turn. */
    fun next() { if (game?.winner != null) return; worker.execute { eye?.turnEnded() }; advance() }

    fun replace(i: Int, h: Hit) {
        recordTo?.let { d -> val was = game?.turn?.darts?.getOrNull(i)?.label; worker.execute { runCatching { File(d, "corrections.txt").appendText("${System.currentTimeMillis()} dart ${i + 1}: $was -> ${h.label}\n") } } } // helps training
        game?.replace(i, h); unsure = unsure - i; call(i)
    }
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
        if (server != null) stopMonitor() else startMonitor()
        prefs.edit().putBoolean("monitor", server != null).apply()
    }

    /** Shows the scores in the browser again when that was on the last time. */
    fun resumeMonitor() { if (server == null && prefs.getBoolean("monitor", false)) startMonitor() }

    private fun startMonitor() {
        val ip = address() ?: run { monitorUrl = t("Kein WLAN gefunden", "No Wi-Fi found"); return }
        // Kept, so that the address can be saved as a bookmark.
        val code = prefs.getString("code", null) ?: (100000 + java.security.SecureRandom().nextInt(900000)).toString().also { prefs.edit().putString("code", it).apply() }
        val page = ctx.assets.open("monitor.html").use { it.readBytes() }
        try {
            server = MonitorServer(8080, code, object : MonitorServer.Source {
                override fun state() = stateJson
                override fun page() = page
                override fun settings() = onMain { this@Controller.settings().json() }
                override fun change(key: String, value: String) = onMain { if (key.startsWith("dart.")) correct(key.removePrefix("dart."), value) else this@Controller.settings().with(key, value)?.let { apply(it); true } ?: false }
                override fun act(what: String) = onMain { this@Controller.act(what) }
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

    private companion object { const val SETTLE = 1500L }

    fun close() { stopMonitor(); speaker.close(); worker.shutdown() }
}
