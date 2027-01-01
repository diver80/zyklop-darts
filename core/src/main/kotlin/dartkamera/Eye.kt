package dartkamera

sealed interface Sight {
    data object NoBoard : Sight
    data object Moving : Sight
    data object Calm : Sight
    data object Calibrated : Sight
    data object Cleared : Sight
    data class Darts(val darts: List<NewDart>) : Sight
}

/** Detection variants, compared by the evaluation tools. */
data class Tuning(val skipKnown: Boolean = true, val minCells: Int = 12, val twice: Boolean = false, val compare: Boolean = true, val sure: Float = 0.3f, val maybe: Float = 0.03f, val warn: Float = 0.6f, val snapMm: Double = 8.0)

/** Watches a fixed camera: waits for calm, reports new darts and when all darts were pulled. Not thread safe. */
class Eye(private val vision: Vision, private val useNet: Boolean = true, private val tuning: Tuning = Tuning()) {
    var calibration: Calibration? = null; private set
    private val known = ArrayList<NewDart>()
    private var last: Snapshot? = null
    private var before: Snapshot? = null
    private var beforePicture: Img? = null
    private var empty: Snapshot? = null
    private var ignoreUntilCleared = false
    private var odd = 0
    private var tries = 0
    private var manual = false

    /** Uses a position set by hand; it is kept until [recalibrate]. */
    fun adopt(c: Calibration) { recalibrate(); calibration = c; manual = true }

    fun recalibrate() { calibration = null; manual = false; known.clear(); last = null; before = null; beforePicture = null; empty = null; ignoreUntilCleared = false; odd = 0; tries = 0 }

    /** The turn was ended by hand; darts still in the board are ignored until they are pulled. */
    fun turnEnded() { ignoreUntilCleared = known.isNotEmpty() }

    fun look(im: Img): Sight {
        val cal = calibration ?: run {
            val c = vision.calibrate(im) ?: return Sight.NoBoard
            calibration = c; val s = Snapshot(im, c)
            last = s; before = s; empty = s; beforePicture = im
            return Sight.Calibrated
        }
        val now = Snapshot(im, cal)
        val prev = last ?: run { last = now; before = now; empty = now; beforePicture = im; return Sight.Calibrated }
        last = now
        if (Change.blobs(now.changed(prev), now.w, now.h).isNotEmpty()) return Sight.Moving
        val ref = before!!; val bare = empty!!

        if (known.isNotEmpty()) {
            val c = now.changed(bare)
            val gone = known.all { d -> d.cells.count { c[it] } < d.cells.size * 0.2 }
            val quiet = c.count { it } < c.size * 0.18
            if (gone && quiet) {
                known.clear(); ignoreUntilCleared = false; tries = 0; odd = 0
                if (!manual) vision.calibrate(im)?.let { n -> if (shift(n, cal) > 2.0) calibration = n }
                val s = Snapshot(im, calibration!!); last = s; before = s; empty = s; beforePicture = im
                return Sight.Cleared
            }
        }
        val ch = Change.changes(now, ref, bare, tuning.minCells)
        if (ch == null) return disturbed(im, cal)
        if (ch.none { Change.isLarge(it, now) }) odd = 0
        if (ch.isEmpty()) { tries = 0; before = now; beforePicture = im; if (known.isEmpty()) empty = now; return Sight.Calm }
        if (ignoreUntilCleared || known.size >= 3) return Sight.Calm
        if (useNet && vision.comparesPictures && tuning.compare) {
            val tips = vision.newTips(im, beforePicture!!, cal).filter { it.conf >= tuning.maybe && kotlin.math.hypot(it.board.x, it.board.y) < Board.SURFACE }
            val body = ch.filter { b -> !Change.isLarge(b, now) || (tips.firstOrNull()?.conf ?: 0f) >= tuning.sure }
            if (body.isEmpty()) return disturbed(im, cal)
            val cells = body.flatMap { it.cells.asList() }.toIntArray()
            // One throw brings one dart; a second one counts only if it is just as clear and somewhere else.
            val good = tips.filter { it.conf >= tuning.sure }.let { g -> g.take(1) + g.drop(1).filter { it.conf >= 0.7f && it.board.dist(g[0].board) > 15 } }
            // Without a clear tip the best guess counts only if something as large as a dart has appeared.
            val take = good.ifEmpty { if (body.any { it.cells.size >= 90 }) tips.take(1) else emptyList() }.take(3 - known.size)
            if (take.isEmpty()) { if (++tries >= 4) { before = now; beforePicture = im; tries = 0 }; return Sight.Calm }
            // The single-picture network places a tip more exactly once it is known which dart is meant.
            val exact = if (tuning.snapMm > 0) Change.unknown(vision.darts(im, cal, 0.05f, null), known.map { it.board }) else emptyList()
            val fresh = take.map { t ->
                val e = exact.filter { it.board.dist(t.board) < tuning.snapMm }.maxByOrNull { it.conf / (1 + it.board.dist(t.board) / 5) } ?: t
                NewDart(e.board, e.image, t.conf >= tuning.warn, t.conf, cells)
            }
            tries = 0; known += fresh; before = now; beforePicture = im
            return Sight.Darts(fresh)
        }
        val seen = if (!useNet) emptyList() else if (tuning.twice) vision.dartsTwice(im, cal, 0.05f) else vision.darts(im, cal, 0.05f, null)
        val tips = if (tuning.skipKnown) Change.unknown(seen, known.map { it.board }) else seen
        val fresh = Change.newDarts(im, cal, now, ch, tips, 3 - known.size)
        if (fresh.isEmpty() && ch.any { Change.isLarge(it, now) }) return disturbed(im, cal)
        if (fresh.isEmpty()) { if (++tries >= 4) { before = now; beforePicture = im; tries = 0 }; return Sight.Calm }
        tries = 0; known += fresh; before = now; beforePicture = im
        return Sight.Darts(fresh)
    }

    /** A person in the picture, or the camera was moved: after a while the board is located again. */
    private fun disturbed(im: Img, cal: Calibration): Sight {
        if (++odd < 12) return Sight.Moving
        odd = 0
        val n = if (manual) cal else vision.calibrate(im) ?: return Sight.NoBoard
        calibration = n
        val s = Snapshot(im, n); last = s; before = s; empty = s; beforePicture = im
        known.clear(); ignoreUntilCleared = false // cannot be compared any more; the turn is then ended by hand
        return Sight.Calibrated
    }

    private fun shift(a: Calibration, b: Calibration) =
        (0 until 8).maxOf { Board.polar(170.0, it * 45.0).let { p -> b.toBoard.map(a.toImage.map(p)).dist(p) } }
}
