package dartkamera.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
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

    val appVersion = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.BUILD_TIME}"
    var game by mutableStateOf<Game?>(null); private set
    var savedGame by mutableStateOf<Game?>(null); private set
    var version by mutableIntStateOf(0); private set
    var statsVersion by mutableIntStateOf(0); private set
    var showStats by mutableStateOf(false)
    var unsure by mutableStateOf(emptySet<Int>()); private set
    var status by mutableStateOf("…"); private set
    var calibration by mutableStateOf<Calibration?>(null); private set
    var frame by mutableStateOf<Bitmap?>(null); private set
    var lookMs by mutableLongStateOf(0); private set
    var monitorUrl by mutableStateOf<String?>(null); private set
    /** The name that answers in this network, such as zyklop.local; null while it is unknown. */
    var monitorName by mutableStateOf<String?>(null); private set
    /** A browser that waits to be let in. */
    var pairing by mutableStateOf<MonitorServer.Pairing?>(null); private set
    var monitorEnabled by mutableStateOf(prefs.getBoolean("monitor", true)); private set
    val store = StatsStore()
    private val statsFile = File(ctx.filesDir, "stats.json")
    var slots by mutableStateOf(loadInitialSlots()); private set
    val names get() = slots.map { it.name }
    private var rememberedSlots: List<PlayerSlot> = slots
    var mode by mutableStateOf(GameMode.fromId(prefs.getString("mode", null)))
    var start by mutableIntStateOf(prefs.getInt("start", 501))
    var legsToWin by mutableIntStateOf(prefs.getInt("legsToWin", 1).coerceIn(1, 15))
    var setsToWin by mutableIntStateOf(prefs.getInt("setsToWin", 1).coerceIn(1, 15))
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
    var zoom by mutableFloatStateOf(prefs.getFloat("zoom", 1f))
    var minZoom by mutableFloatStateOf(1f)
    var maxZoom by mutableFloatStateOf(1f)
    var onZoom: ((Float) -> Unit)? = null
    var hasLight by mutableStateOf(false)
    /** Part of the camera picture to look at; null for all of it. */
    @Volatile var region: Rect? = null; private set
    private var shown: Crop? = null
    /** How the last picture of the whole view was made; positions set by hand refer to it. */
    private var overview: Crop? = null
    /** Called with the middle of the board when the camera should focus and expose for it. */
    var onBoard: ((Pt) -> Unit)? = null
    @Volatile private var focused = false
    private var wholeCalibration: Calibration? = null
    private var misses = 0
    @Volatile private var pause = 60L
    @Volatile private var calm = 0
    /** Time between two pictures: short while something moves, longer while nothing happens, so the phone stays cool. */
    val frameGap get() = if (calibrating) 110L else if (idle) 1000L else if (calm >= 6) 220L else 110L
    /** No game is running, so nobody waits for the next picture. */
    @Volatile private var idle = true
    /** Test aid: pictures of each throw are kept here for training. */
    var recordTo: File? = null
    private var moved = false
    /** Something the players must know before they go on throwing. */
    private var alert = false
    /** Raised when the turn is ended by hand, so that a look that began before does not count for the next player. */
    @Volatile private var turnNo = 0
    private var cleared = 0L
    /** The darts of the turn shown are already out, because it was reopened or won the match. The next dart belongs to the next player. */
    private var pulled = false
    private var lastKept: Sight? = null
    private var server: MonitorServer? = null
    private val pageBytes by lazy { ctx.assets.open("monitor.html").use { it.readBytes() } }
    private val pageVersion by lazy { pageBytes.contentHashCode() }
    @Volatile private var stateJson = Json.state(null, emptySet(), "", 0)
    @Volatile private var latest: Bitmap? = null
    @Volatile private var latestAt = 0L
    private var coded: Pair<Bitmap, ByteArray>? = null

    init {
        loadStats()
        syncSlotProfileNames()
        loadSavedCalibration()
        worker.execute {
            try {
                val v = Vision(Nets(AssetNet(ctx, "crossings.onnx"), AssetNet(ctx, "orientation.onnx"), AssetNet(ctx, "darts.onnx"), AssetNet(ctx, "tip.onnx"), AssetNet(ctx, "darts640.onnx")))
                vision = v; eye = Eye(v)
                AppLog.log("Init", "ONNX-Netze geladen")
                main.post { showStatus(t("Suche die Scheibe …", "Looking for the board …")) }
            } catch (e: Throwable) { Log.e("Zyklop", "load", e); AppLog.error("Init", "Netze laden fehlgeschlagen", e); main.post { showStatus(t("Erkennung konnte nicht geladen werden", "Detection could not be loaded") + ": ${e.message}", true) } }
        }
    }

    private fun loadInitialSlots(): List<PlayerSlot> {
        val raw = prefs.getString("slots", null)
        if (!raw.isNullOrBlank()) {
            val parsed = raw.split("\n").map { line ->
                if ('\t' in line) PlayerSlot(line.substringBefore('\t').ifBlank { null }, line.substringAfter('\t'))
                else PlayerSlot(null, line)
            }
            if (parsed.isNotEmpty()) return parsed
        }
        val legacy = (prefs.getString("names", null) ?: if (java.util.Locale.getDefault().language == "de") "Spieler 1" else "Player 1").split("\n")
        return legacy.map { PlayerSlot(null, it) }
    }

    private fun loadStats() {
        if (!statsFile.isFile && !File(statsFile.path + ".bak").isFile) return
        runCatching { store.importJson(String(android.util.AtomicFile(statsFile).readFully()), merge = false).let { if (!it.ok) error(it.error ?: "?") } }.onFailure {
            // Kept aside, because the next finished leg would overwrite it.
            AppLog.error("Stats", "load", it); runCatching { statsFile.copyTo(File(ctx.filesDir, "stats-unreadable.json"), overwrite = true) }
        }
        statsVersion++
    }

    /** Written to the disk completely before the old file goes, so an empty battery costs nothing. False when that failed. */
    private fun saveStats(): Boolean {
        val f = android.util.AtomicFile(statsFile)
        val ok = runCatching { val o = f.startWrite(); try { o.write(store.statsJson().toByteArray()); f.finishWrite(o) } catch (e: Throwable) { f.failWrite(o); throw e } }
            .onFailure { AppLog.error("Stats", "save", it); showStatus(t("Statistik konnte nicht gespeichert werden", "Statistics could not be saved"), true) }.isSuccess
        statsVersion++
        return ok
    }

    private fun syncSlotProfileNames() {
        slots = slots.map { s ->
            val pid = s.profileId ?: return@map s
            val p = store.profile(pid)
            if (p != null) PlayerSlot(p.id, p.name) else PlayerSlot(null, s.name)
        }
        rememberedSlots = slots
    }

    private fun savedSummaryText(g: Game? = savedGame): String {
        val s = g ?: return ""
        val what = when (s.mode) { GameMode.X01 -> "${s.start}"; GameMode.CLOCK -> "Around the Clock"; GameMode.CRICKET -> "Cricket" }
        return "${s.names.joinToString(" · ")} · $what · Set ${s.setNumber}, Leg ${s.legNumber}"
    }

    private fun showStatus(s: String, alert: Boolean = false) { if (s != status || alert != this.alert) { status = s; this.alert = alert; publish(false) } }
    /** Loads an unfinished game from storage so the setup screen can offer to resume it. */
    fun loadSaved(text: String? = prefs.getString("game", null)) {
        savedGame = text?.let { Game.load(it) }?.takeIf { it.winner == null }
        publish()
    }
    /** Resumes the unfinished game that was saved before the app restarted. */
    fun resumeSaved() {
        val g = savedGame ?: return
        game = g; savedGame = null; unsure = emptySet(); pulled = g.turnDone; applyCalibration(); publish()
    }
    /** Goes on with the game that was running when the app was closed. */
    fun restore(text: String? = prefs.getString("game", null)) {
        val g = text?.let { Game.load(it) } ?: return
        if (g.winner == null) { game = g; savedGame = null; pulled = g.turnDone; applyCalibration(); publish() }
    }

    /** Shows the current state everywhere; [changed] is false when only the status line is new, which happens with every movement. */
    private fun publish(changed: Boolean = true) {
        if (changed) game?.let { g ->
            if (store.syncGame(g)) saveStats()
            val now = g.save(); if (now != prefs.getString("game", null)) prefs.edit().putString("game", now).apply()
        }
        idle = game?.let { it.winner != null } ?: true
        version++; stateJson = Json.state(game, unsure, status, speaker.lastId, if (uiEnglish) "en" else "de", pageVersion, savedGame != null, savedSummaryText(), settings().json().hashCode(), alert)
    }

    fun t(de: String, en: String) = if (uiEnglish) en else de

    fun changeLanguage(en: Boolean) {
        uiEnglish = en; english = en
        val rename: (String) -> String = { n ->
            Regex("(?:Spieler|Player) (\\d+)").matchEntire(n)?.let { t("Spieler", "Player") + " " + it.groupValues[1] }
                ?: Regex("(?:Gast|Guest) (\\d+)").matchEntire(n)?.let { t("Gast", "Guest") + " " + it.groupValues[1] }
                ?: n
        }
        slots = slots.map { if (it.isGuest) it.copy(name = rename(it.name)) else it }
        rememberedSlots = rememberedSlots.map { if (it.isGuest) it.copy(name = rename(it.name)) else it }
        save(); publish()
    }
    private fun say(s: String) { if (s.isNotEmpty()) speaker.say(s, voice, english, rate); publish() }

    /** Player 1 gets the first name out of an account such as anna.berg@example.com. */
    fun nameFromAccount(account: String) {
        val n = firstName(account); if (n.isEmpty()) return
        val existing = store.profiles.firstOrNull { it.name.equals(n, ignoreCase = true) } ?: store.addProfile(n)?.also { saveStats() }
        val first = if (existing != null) PlayerSlot(existing.id, existing.name) else PlayerSlot(null, n)
        updateSlots(listOf(first) + slots.drop(1))
    }

    fun updateSlots(newSlots: List<PlayerSlot>) {
        if (newSlots.isEmpty()) return
        game?.renameGuests(slots, newSlots)
        slots = newSlots.take(8)
        rememberedSlots = slots + rememberedSlots.drop(slots.size)
        save(); publish()
    }

    fun setPlayers(n: List<String>) {
        updateSlots(n.mapIndexed { i, name -> PlayerSlot(slots.getOrNull(i)?.profileId, name) })
    }

    fun setSlotName(i: Int, name: String) {
        if (i !in slots.indices) return
        val clean = name.replace("\n", "").take(20)
        updateSlots(slots.mapIndexed { k, s -> if (k == i) PlayerSlot(null, clean) else s })
    }

    fun assignProfile(i: Int, profileId: String?) {
        if (i !in slots.indices) return
        val updated = if (profileId == null) PlayerSlot(null, slots[i].name.ifBlank { t("Gast", "Guest") + " ${i + 1}" })
        else store.profile(profileId)?.let { PlayerSlot(it.id, it.name) } ?: return
        updateSlots(slots.mapIndexed { k, s -> if (k == i) updated else s })
    }

    fun addGuest() {
        if (slots.size >= 8) return
        val guestNo = slots.count { it.isGuest } + 1
        updateSlots(slots + PlayerSlot(null, t("Gast", "Guest") + " $guestNo"))
    }

    fun moveSlot(from: Int, to: Int) {
        if (from !in slots.indices || to !in slots.indices || from == to) return
        val list = slots.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        updateSlots(list)
    }

    fun shuffleSlots() {
        if (slots.size < 2) return
        updateSlots(slots.shuffled())
    }

    fun setPlayerCount(count: Int) {
        val c = count.coerceIn(1, 8)
        val merged = slots + rememberedSlots.drop(slots.size)
        rememberedSlots = merged
        val usedProfiles = merged.take(c).mapNotNull { it.profileId }.toMutableSet()
        val unusedProfiles = store.profiles.filter { it.id !in usedProfiles }.iterator()
        slots = List(c) { i ->
            merged.getOrNull(i)?.takeIf { it.name.isNotBlank() }
                ?: if (unusedProfiles.hasNext()) unusedProfiles.next().let { PlayerSlot(it.id, it.name) }
                else PlayerSlot(null, t("Gast", "Guest") + " ${i + 1}")
        }
        save(); publish()
    }

    fun addProfile(name: String, assignToSlot: Int? = null): Profile? {
        val p = store.addProfile(name) ?: return null
        saveStats()
        if (assignToSlot != null && assignToSlot in slots.indices) assignProfile(assignToSlot, p.id)
        else if (assignToSlot == -1 && slots.size < 8) updateSlots(slots + PlayerSlot(p.id, p.name))
        else publish()
        return p
    }

    fun renameProfile(id: String, name: String): Boolean {
        if (!store.renameProfile(id, name)) return false
        val clean = store.profile(id)?.name ?: return false
        saveStats()
        slots = slots.map { if (it.profileId == id) it.copy(name = clean) else it }
        rememberedSlots = rememberedSlots.map { if (it.profileId == id) it.copy(name = clean) else it }
        game?.let { g ->
            val updated = g.names.mapIndexed { idx, old -> if (g.profileIds.getOrNull(idx) == id) clean else old }
            g.rename(updated)
        }
        save(); publish()
        return true
    }

    fun deleteProfile(id: String, deleteStats: Boolean = false): Boolean {
        if (!store.deleteProfile(id, deleteStats)) return false
        saveStats()
        slots = slots.map { if (it.profileId == id) PlayerSlot(null, it.name) else it }
        rememberedSlots = rememberedSlots.map { if (it.profileId == id) PlayerSlot(null, it.name) else it }
        save(); publish()
        return true
    }

    fun save() = prefs.edit().putString("names", names.joinToString("\n"))
        .putString("slots", slots.joinToString("\n") { "${it.profileId ?: ""}\t${it.name}" })
        .putString("mode", mode.id)
        .putInt("start", start).putInt("legsToWin", legsToWin).putInt("setsToWin", setsToWin).putBoolean("doubleOut", doubleOut)
        .putBoolean("english", english).putBoolean("uiEnglish", uiEnglish).putBoolean("voice", voice).putBoolean("light", light).putFloat("rate", rate)
        .putBoolean("monitor", monitorEnabled).putFloat("zoom", zoom).putBoolean("manual", manual)
        .also { e ->
            val cal = if (manual) (wholeCalibration ?: calibration) else null
            if (cal != null) e.putString("handles", cal.handles.joinToString(";") { "${it.x},${it.y}" }) else e.remove("handles")
            Call.entries.forEach { e.putBoolean("call.${it.id}", it in calls) }
        }.apply().also { publish(false) }

    private fun loadSavedCalibration() {
        if (!prefs.getBoolean("manual", false)) return
        val pts = prefs.getString("handles", null)?.split(";")?.mapNotNull {
            val p = it.split(","); if (p.size == 2) Pt(p[0].toDoubleOrNull() ?: return@mapNotNull null, p[1].toDoubleOrNull() ?: return@mapNotNull null) else null
        } ?: return
        if (pts.size != 4) return
        Calibration.fromHandles(pts)?.let { manual = true; wholeCalibration = it; calibration = it }
    }

    fun startGame() {
        val cleanSlots = slots.mapIndexed { i, s ->
            val n = s.name.trim().ifEmpty { (if (s.isGuest) t("Gast", "Guest") else t("Spieler", "Player")) + " ${i + 1}" }
            // One profile can only play once: two results of the same leg would overwrite each other.
            PlayerSlot(s.profileId?.takeIf { id -> slots.take(i).none { it.profileId == id } }, n)
        }
        slots = cleanSlots
        rememberedSlots = cleanSlots + rememberedSlots.drop(cleanSlots.size); save()
        val rematch = game != null
        game = Game(cleanSlots.map { it.name }, start, doubleOut, legsToWin, setsToWin, profileIds = cleanSlots.map { it.profileId }, mode = mode)
        savedGame = null; unsure = emptySet(); turnNo++; pulled = false; cleared = 0
        if (rematch) worker.execute { eye?.turnEnded() } else applyCalibration()
        say(caller.start(names))
    }

    private fun settings() = Settings(
        names, start, doubleOut, calls, english, uiEnglish, voice, rate, light, hasLight,
        game?.let { it.winner == null } == true, legsToWin, setsToWin,
        slots, store.profiles.toList(), zoom, minZoom, maxZoom, savedGame != null, savedSummaryText(), mode, appVersion
    )

    private fun apply(s: Settings) {
        game?.renameGuests(slots, s.slots)
        slots = s.slots; rememberedSlots = s.slots + rememberedSlots.drop(s.slots.size)
        mode = s.mode
        start = s.start; legsToWin = s.legsToWin; setsToWin = s.setsToWin; doubleOut = s.doubleOut; calls = s.calls; voice = s.voice; rate = s.rate; light = s.light; english = s.english
        if (s.zoom != zoom) { zoom = s.zoom.coerceIn(minZoom, maxOf(minZoom, maxZoom)); onZoom?.invoke(zoom) }
        if (s.uiEnglish != uiEnglish) changeLanguage(s.uiEnglish) else save()
        publish()
    }

    /** With the access code, so that a bookmarked address still fits after the app was installed anew. */
    fun exportBackupJson(): String = store.backupJson(settings().json().dropLast(1) + ""","code":${Json.str(prefs.getString("code", "").orEmpty())}}""")
    fun exportStatsCsv(): String = store.toCsv()
    fun diagnosticSummary(): String = "Mode: ${mode.id} ($start, DO=$doubleOut, ${legsToWin}L/${setsToWin}S) · Profiles: ${store.profiles.size} · Records: ${store.records.size} · Playing: ${game != null} · Monitor: ${server != null}"
    fun exportLogText(): String = AppLog.dump(diagnosticSummary())
    fun githubIssueUrl(): String = AppLog.githubIssueUrl(extra = diagnosticSummary())

    fun importBackupJson(text: String, merge: Boolean): Pair<Boolean, String> {
        val res = store.importJson(text, merge)
        if (!res.ok) return false to """{"ok":false,"error":${Json.str(res.error ?: "Fehler beim Import")}}"""
        if (!merge && statsFile.isFile) runCatching { statsFile.copyTo(File(ctx.filesDir, "stats-before-import.json"), overwrite = true) } // the file still holds the old state
        if (!saveStats()) return false to """{"ok":false,"error":${Json.str(t("Speichern fehlgeschlagen", "Saving failed"))}}"""
        var moved = ""
        if (!merge) {
            res.settings?.let { m ->
                (m["code"] as? String)?.takeIf { Regex("[1-9][0-9]{5}").matches(it) && it != prefs.getString("code", null) }?.let { code ->
                    moved = code; prefs.edit().putString("code", code).apply()
                    if (server != null) main.postDelayed({ if (server != null) { stopMonitor(); startMonitor() } }, 1000) // after the answer has reached the browser
                }
                (m["mode"] as? String)?.let { mode = GameMode.fromId(it) }
                (m["start"] as? Number)?.toInt()?.takeIf { it in Settings.STARTS }?.let { start = it }
                (m["legs"] as? Number)?.toInt()?.takeIf { it in 1..15 }?.let { legsToWin = it }
                (m["sets"] as? Number)?.toInt()?.takeIf { it in 1..15 }?.let { setsToWin = it }
                (m["doubleOut"] as? Boolean)?.let { doubleOut = it }
                (m["voice"] as? Boolean)?.let { voice = it }
                (m["english"] as? Boolean)?.let { english = it }
                (m["uiEnglish"] as? Boolean)?.let { uiEnglish = it }
                (m["rate"] as? Number)?.toFloat()?.takeIf { it in 0.5f..2f }?.let { rate = it }
                (m["light"] as? Boolean)?.let { light = it }
                (m["calls"] as? List<*>)?.mapNotNull { it as? Map<*, *> }?.let { l -> calls = Call.entries.filter { e -> l.firstOrNull { it["id"] == e.id }?.get("on") as? Boolean ?: (e in calls) }.toSet() }
                val rawSlots = m["slots"] as? List<*>
                val importedSlots = rawSlots?.mapNotNull { item ->
                    val sm = item as? Map<*, *> ?: return@mapNotNull null
                    val pid = (sm["profileId"] as? String)?.takeIf { store.profile(it) != null }
                    val nm = StatsStore.cleanName((sm["name"] as? String).orEmpty())
                    if (nm.isEmpty()) null else PlayerSlot(pid, pid?.let { store.profile(it)?.name } ?: nm)
                }?.takeIf { it.isNotEmpty() }
                if (importedSlots != null) slots = importedSlots
            }
        }
        syncSlotProfileNames(); save(); publish()
        return true to """{"ok":true,"profiles":${res.profilesImported},"records":${res.recordsImported}${if (moved.isEmpty()) "" else ""","code":"$moved""""}}"""
    }

    /** Runs [f] on the main thread and waits for it; for the server threads. */
    private fun <T> onMain(f: () -> T): T = java.util.concurrent.FutureTask(f).also { main.post(it) }.get(3, java.util.concurrent.TimeUnit.SECONDS)

    /** A dart typed in the browser; an empty text deletes it. */
    private fun correct(which: String, text: String): Boolean {
        val i = which.toIntOrNull() ?: return false; val g = game ?: return false
        val typed = text.substringBefore('\n'); val hit = if (typed.isEmpty()) null else Hit.parse(typed) ?: return false
        var done = false
        onTurn(text.substringAfter('\n', g.turnId)) {
            val n = g.turn.darts.size
            done = i in 0..2 && if (hit == null) i < n else i < n || i == n && !g.turnDone
            if (done) { if (hit == null) remove(i) else replace(i, hit) }
        }
        return done
    }

    private fun act(what: String): Boolean {
        when (what) {
            "game" -> { if (calibrating) closeCalibration(); startGame() }
            "resume" -> { if (savedGame == null) return false; if (calibrating) closeCalibration(); resumeSaved() }
            "quit" -> { if (game == null) return false; quit() }
            "shuffle" -> { shuffleSlots() }
            "board" -> { if (game == null || calibrating) return false; manual = false; applyCalibration() }
            "turn20.left" -> { if (calibration == null) return false; turn20(-1); if (game != null) applyCalibration() }
            "turn20.right" -> { if (calibration == null) return false; turn20(1); if (game != null) applyCalibration() }
            "test" -> speaker.say(if (english) "Triple 20, total 100" else "Triple 20, zusammen 100", voice, english, rate).also { publish() }
            "next" -> { if (game == null) return false; next() }
            "undo" -> { if (game == null) return false; undo() }
            else -> return false
        }
        return true
    }

    private fun handleProfileOp(key: String, value: String): Boolean = when (key) {
        "profile.add" -> addProfile(value) != null
        "profile.addAndSelect" -> addProfile(value, -1) != null
        "profile.rename" -> {
            val parts = value.split("\n", limit = 2)
            parts.size == 2 && renameProfile(parts[0], parts[1])
        }
        "profile.delete" -> {
            val parts = value.split("\n", limit = 2)
            deleteProfile(parts[0], parts.getOrNull(1) == "1")
        }
        else -> false
    }

    fun quit() { game = null; savedGame = null; unsure = emptySet(); prefs.edit().remove("game").apply(); publish() }

    private fun applyCalibration() {
        val c = if (manual) (wholeCalibration ?: calibration) else calibration
        if (manual && c != null) {
            // Set by hand on the whole picture; the game then looks at the part around the board.
            val here = overview; val near = here?.closer(c); val moved = near?.let { here.move(c, it) }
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
    fun closeCalibration() { calibrating = false; if (manual && calibration != null) { wholeCalibration = calibration; save() }; if (game != null) applyCalibration() }
    fun autoCalibration() { manual = false; calibration = null; wholeCalibration = null; save() }

    /** Freezes the current position for hand adjustment; without a detected board a circle is offered. */
    fun manualCalibration() {
        val b = frame ?: return; manual = true
        if (calibration == null) calibration = Calibration.circle(b.width / 2.0, b.height / 2.0, minOf(b.width, b.height) * 0.35)
        wholeCalibration = calibration; save()
    }
    fun turn20(segments: Int) {
        // During a game the board is known in the cut-out, but positions set by hand belong to the whole view.
        val near = shown; val whole = overview
        val c = (if (manual) wholeCalibration else null) ?: calibration?.let { if (near?.region != null && whole != null) near.move(it, whole) else it } ?: return
        manual = true; calibration = c.turned(segments); wholeCalibration = calibration; save()
    }
    fun moveHandle(i: Int, dx: Double, dy: Double) {
        val h = calibration?.handles ?: return
        Calibration.fromHandles(h.mapIndexed { k, p -> if (k == i) Pt(p.x + dx, p.y + dy) else p })?.let { calibration = it; wholeCalibration = it; save() }
    }

    private fun calibrationLook(b: Bitmap) {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val c = vision?.calibrate(Img(b.width, b.height, px))
        main.post { if (calibrating && !manual) calibration = c }
    }

    /** Camera thread: shows the picture and starts a look when the previous one is finished. */
    fun onFrame(b: Bitmap, crop: Crop = Crop(null, 1.0, b.width, b.height)) {
        latest = b; latestAt = SystemClock.elapsedRealtime(); main.post { frame = b; shown = crop; if (crop.region == null) overview = crop }
        val now = SystemClock.elapsedRealtime()
        val align = calibrating
        if ((if (align) manual else game == null) || now - lastLook < (if (align) 400 else pause) || !busy.compareAndSet(false, true)) return
        lastLook = now; val turn = turnNo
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
                misses = if (s is Sight.NoBoard) misses + 1 else if (s is Sight.Moving) misses else 0 // a search is a row of Moving with NoBoard at its end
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
                main.post { if (!calibrating && game != null) { lookMs = ms; calibration = e.calibration; if (turn == turnNo || s !is Sight.Darts && s != Sight.Cleared) onSight(s) } }
            } catch (x: Throwable) { Log.e("Zyklop", "look", x); AppLog.error("Vision", "look", x); main.post { showStatus(t("Fehler bei der Erkennung", "Detection error") + ": ${x.message}", true) } }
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
            Sight.NoBoard -> showStatus(t("Keine Scheibe gefunden", "No board found"), true)
            Sight.Occupied -> showStatus(t("Alle Darts herausziehen", "Pull all darts"), true)
            Sight.Calibrated -> showStatus(t("Bereit", "Ready"))
            Sight.Moving -> if (!alert) showStatus(t("Bewegung …", "Movement …"))
            Sight.Calm -> showStatus(when {
                g.winner != null -> t("Spiel beendet", "Game over")
                g.setWinner != null -> t("Set gewonnen – Darts herausziehen", "Set won – pull your darts")
                g.legWinner != null -> t("Leg gewonnen – Darts herausziehen", "Leg won – pull your darts")
                g.turnDone -> t("Darts herausziehen", "Pull your darts")
                else -> t("Bereit", "Ready")
            })
            is Sight.Darts -> { if (pulled && g.turnDone && g.winner == null) advance(); s.darts.forEach { d -> add(Board.score(d.board), d.sure) } }
            Sight.Cleared -> if (g.winner != null) pulled = true else if (g.turn.darts.isNotEmpty()) { advance(); cleared = SystemClock.elapsedRealtime() }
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
        g.next(); unsure = emptySet(); pulled = false; publish()
        say(caller.turn(g))
    }

    /** "Weiter" pressed: darts still in the board belong to the finished turn. */
    fun next() {
        val g = game ?: return; if (g.winner != null) return
        // Pressed just after the darts were pulled: the turn has already passed on, and the next player must not be skipped.
        if (g.turn.darts.isEmpty() && SystemClock.elapsedRealtime() - cleared < 2000) return
        turnNo++; worker.execute { eye?.turnEnded() }; advance()
    }

    /** Changes darts of the turn [id], even if the next player is already up; false when that one has thrown. */
    fun onTurn(id: String, f: () -> Unit): Boolean {
        val g = game ?: return false; val before = g.turnId
        if (!g.correct(id, f)) return false
        if (before != id) { if (g.turnId == id) pulled = true; publish() }
        return true
    }

    fun replace(i: Int, h: Hit) {
        recordTo?.let { d -> val was = game?.turn?.darts?.getOrNull(i)?.label; worker.execute { runCatching { File(d, "corrections.txt").appendText("${System.currentTimeMillis()} dart ${i + 1}: $was -> ${h.label}\n") } } } // helps training
        game?.replace(i, h); unsure = unsure - i; call(i)
    }
    fun remove(i: Int) { game?.turn?.darts?.getOrNull(i)?.pos?.let { p -> worker.execute { eye?.forget(p) } }; game?.remove(i); unsure = unsure.filter { it != i }.map { if (it > i) it - 1 else it }.toSet(); publish() }
    fun undo() { game?.let { g -> if (g.turn.darts.isEmpty()) pulled = true; g.undo() }; unsure = emptySet(); publish() }

    fun savePhoto(): Boolean = try {
        val b = latest!!
        val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "dart-${System.currentTimeMillis()}.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Zyklop") })!!
        ctx.contentResolver.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    } catch (e: Exception) { Log.e("Zyklop", "photo", e); false }

    fun toggleMonitor(on: Boolean = !monitorEnabled) {
        monitorEnabled = on
        save()
        if (on) { if (server == null) startMonitor() } else stopMonitor()
    }

    /** Shows the scores in the browser again when that was on the last time. */
    fun resumeMonitor() { if (server == null && monitorEnabled) startMonitor() }

    private fun startMonitor() {
        watchNetwork()
        val ip = address() ?: run { monitorUrl = t("Kein WLAN gefunden", "No Wi-Fi found"); AppLog.log("Monitor", "Kein WLAN"); return }
        // Kept, so that the address can be saved as a bookmark.
        val code = prefs.getString("code", null) ?: (100000 + java.security.SecureRandom().nextInt(900000)).toString().also { prefs.edit().putString("code", it).apply() }
        val page = pageBytes
        try {
            server = MonitorServer(8080, code, object : MonitorServer.Source {
                override fun state(): String { watched(); return stateJson }
                override fun page() = page
                override fun settings() = onMain { this@Controller.settings().json() }
                override fun change(key: String, value: String) = onMain {
                    when {
                        key.startsWith("dart.") -> correct(key.removePrefix("dart."), value)
                        key.startsWith("profile.") -> handleProfileOp(key, value)
                        else -> this@Controller.settings().with(key, value)?.let { apply(it); true } ?: false
                    }
                }
                override fun act(what: String) = onMain { this@Controller.act(what) }
                override fun stats() = onMain { store.statsJson() }
                override fun exportBackup() = onMain { exportBackupJson() }
                override fun exportCsv() = onMain { exportStatsCsv() }
                override fun importBackup(json: String, merge: Boolean) = onMain { importBackupJson(json, merge) }
                override fun pairing(p: MonitorServer.Pairing) { main.post { pairing = p; watchPairing() } }
                override fun logText() = onMain { exportLogText() }
                override fun speech(id: Int) = speaker.wav(id)
                override fun frame(): ByteArray? {
                    val b = latest ?: return null
                    if (SystemClock.elapsedRealtime() - latestAt > 4000) return null // the app is in the background
                    coded?.let { (of, jpeg) -> if (of === b) return jpeg }
                    val k = 960f / maxOf(b.width, b.height)
                    val s = Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
                    return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray().also { coded = b to it }
                }
            }).also { it.start() }
            monitorUrl = "http://$ip:8080/$code"; takeName(ip)
        } catch (e: Exception) { server = null; AppLog.error("Monitor", "Start fehlgeschlagen", e); monitorUrl = t("Monitor konnte nicht starten", "Monitor could not start") + ": ${e.message}" }
    }

    fun answerPairing(yes: Boolean) { pairing?.allowed = yes; pairing = null }
    private fun watchPairing() { val p = pairing ?: return; if (p.over) pairing = null else main.postDelayed(::watchPairing, 1000) }

    private var mdns: Mdns? = null
    private var named = ""
    private var multicast: WifiManager.MulticastLock? = null
    /** Lets browsers find the phone as zyklop.local. It is only a convenience, so a failure is just noted. */
    private fun takeName(ip: String?) {
        if (ip == named && mdns != null) return
        mdns?.stop(); mdns = null; monitorName = null; named = ip.orEmpty()
        if (ip == null) { multicast?.let { if (it.isHeld) it.release() }; return }
        (multicast ?: ctx.getSystemService(WifiManager::class.java).createMulticastLock("zyklop:name").apply { setReferenceCounted(false) }.also { multicast = it }).acquire()
        lateinit var m: Mdns
        m = Mdns(java.net.InetAddress.getByName(ip) as Inet4Address) { n -> main.post { if (mdns === m) { monitorName = n; AppLog.log("Monitor", "Name: $n") } } }
        mdns = m
        kotlin.concurrent.thread { try { m.start() } catch (e: Exception) { AppLog.error("Monitor", "Name", e) } }
    }

    private fun stopMonitor() { server?.stop(); server = null; pairing = null; takeName(null); monitorUrl = null; seen = 0; wifi?.let { if (it.isHeld) it.release() } }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(n: android.net.Network, p: android.net.LinkProperties) { main.post {
            if (monitorEnabled) { if (server == null) startMonitor() else address()?.let { monitorUrl = "http://$it:8080/${prefs.getString("code", "")}"; takeName(it) } }
        } }
    }
    private var watching = false
    /** Wi-Fi may come later or hand out another address. */
    private fun watchNetwork() { if (!watching) { watching = true; ctx.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(), network) } }

    private var wifi: WifiManager.WifiLock? = null
    /** Without this the phone's Wi-Fi naps between packets and the live picture stutters. */
    private fun keepAwake() { val w = wifi ?: ctx.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "zyklop:monitor").apply { setReferenceCounted(false) }.also { wifi = it }; w.acquire() }
    @Volatile private var seen = 0L
    /** Only while a browser is asking, because it costs power. */
    private fun watched() {
        val old = seen; seen = SystemClock.elapsedRealtime()
        if (old == 0L) main.post { if (server != null) { keepAwake(); main.postDelayed(::rest, 20_000) } else seen = 0 }
    }
    private fun rest() { if (seen == 0L) return; if (SystemClock.elapsedRealtime() - seen > 15_000) { seen = 0; wifi?.let { if (it.isHeld) it.release() } } else main.postDelayed(::rest, 20_000) }

    private fun address(): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        // Android may prefer mobile data although Wi-Fi is there; browsers only reach the phone by Wi-Fi.
        @Suppress("DEPRECATION") val n = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true } ?: cm.activeNetwork
        return cm.getLinkProperties(n)?.linkAddresses?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }?.address?.hostAddress
    }

    private companion object { const val SETTLE = 1500L }

    fun close() { if (watching) ctx.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network); stopMonitor(); speaker.close(); worker.shutdown() }
}
