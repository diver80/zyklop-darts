package dartkamera

sealed interface Sight {
    data object NoBoard : Sight
    data object Moving : Sight
    data object Calm : Sight
    data object Calibrated : Sight
    data object Cleared : Sight
    data class Darts(val darts: List<NewDart>) : Sight
}

/** Watches a fixed camera: waits for calm, reports new darts and when all darts were pulled. Not thread safe. */
class Eye(private val vision: Vision, private val useNet: Boolean = true) {
    var calibration: Calibration? = null; private set
    private val known = ArrayList<NewDart>()
    private var last: Snapshot? = null
    private var before: Snapshot? = null
    private var empty: Snapshot? = null
    private var ignoreUntilCleared = false
    private var odd = 0
    private var tries = 0
    private var manual = false

    /** Uses a position set by hand; it is kept until [recalibrate]. */
    fun adopt(c: Calibration) { recalibrate(); calibration = c; manual = true }

    fun recalibrate() { calibration = null; manual = false; known.clear(); last = null; before = null; empty = null; ignoreUntilCleared = false; odd = 0; tries = 0 }

    /** The turn was ended by hand; darts still in the board are ignored until they are pulled. */
    fun turnEnded() { ignoreUntilCleared = known.isNotEmpty() }

    fun look(im: Img): Sight {
        val cal = calibration ?: run {
            val c = vision.calibrate(im) ?: return Sight.NoBoard
            calibration = c; val s = Snapshot(im, c)
            last = s; before = s; empty = s
            return Sight.Calibrated
        }
        val now = Snapshot(im, cal)
        val prev = last ?: run { last = now; before = now; empty = now; return Sight.Calibrated }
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
                val s = Snapshot(im, calibration!!); last = s; before = s; empty = s
                return Sight.Cleared
            }
        }
        val ch = Change.changes(now, ref, bare)
        if (ch == null) { // a person in the picture, or the camera was moved
            if (++odd < 12) return Sight.Moving
            odd = 0
            val n = if (manual) cal else vision.calibrate(im) ?: return Sight.NoBoard
            calibration = n
            val s = Snapshot(im, n); last = s; before = s; empty = s
            known.clear(); ignoreUntilCleared = false // cannot be compared any more; the turn is then ended by hand
            return Sight.Calibrated
        }
        odd = 0
        if (ch.isEmpty()) { tries = 0; before = now; if (known.isEmpty()) empty = now; return Sight.Calm }
        if (ignoreUntilCleared || known.size >= 3) return Sight.Calm
        val tips = if (useNet) vision.darts(im, cal, 0.05f, null) else emptyList()
        val fresh = Change.newDarts(im, cal, now, ch, tips, 3 - known.size)
        if (fresh.isEmpty()) { if (++tries >= 4) { before = now; tries = 0 }; return Sight.Calm }
        tries = 0; known += fresh; before = now
        return Sight.Darts(fresh)
    }

    private fun shift(a: Calibration, b: Calibration) =
        (0 until 8).maxOf { Board.polar(170.0, it * 45.0).let { p -> b.toBoard.map(a.toImage.map(p)).dist(p) } }
}
