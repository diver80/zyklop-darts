package dartkamera

sealed interface Sight {
    data object NoBoard : Sight
    data object Moving : Sight
    data object Calm : Sight
    data object Calibrated : Sight
    data object Cleared : Sight
    /** Darts from before the start are still in the board; nothing is counted until they are pulled. */
    data object Occupied : Sight
    data class Darts(val darts: List<NewDart>) : Sight
}

/** Detection variants, compared by the evaluation tools. */
data class Tuning(val skipKnown: Boolean = true, val minCells: Int = 12, val twice: Boolean = false, val compare: Boolean = true, val sure: Float = 0.3f, val maybe: Float = 0.03f, val warn: Float = 0.6f, val snapMm: Double = 8.0, val align: Boolean = true, val second: Float = 0.75f, val near: Boolean = true, val hiddenMm: Double = 4.0, val zoom: Double = 1.6, val blend: Boolean = false, val darkMm: Double = 1.5)

/** Watches a fixed camera: waits for calm, reports new darts and when all darts were pulled. Not thread safe. */
class Eye(private val vision: Vision, private val useNet: Boolean = true, private val tuning: Tuning = Tuning()) {
    var calibration: Calibration? = null; private set
    private val known = ArrayList<NewDart>()
    private var last: Snapshot? = null
    private var before: Snapshot? = null
    private var beforePicture: Img? = null
    private var empty: Snapshot? = null
    private var ended = false
    private var occupied = false
    private var odd = 0
    private var tries = 0
    /** Receives all candidates, for the evaluation tools. */
    var trace: ((List<Tip>) -> Unit)? = null
    private var manual = false
    private var grid: Calibration? = null // cells stay where they were while the calibration follows small movements

    /** The last pictures taken for an empty board. A dart nobody noticed may still have been in the newest one. */
    private val bares = ArrayDeque<Img>()
    private var still = 0
    private fun bare(im: Img) { bares.addLast(im); if (bares.size > 3) bares.removeFirst() }

    /** True when [cells] look as they did on an earlier empty board: something was pulled there, nothing has arrived. */
    private fun bareAgain(now: Snapshot, im: Img, parts: List<IntArray>) = bares.any { b ->
        if (b.w != im.w || b.h != im.h) return@any false
        val o = Snapshot(b, grid!!); if (o.isDarkAfter(now) || now.isDarkAfter(o)) return@any false
        val d = now.shiftSince(o)
        val c = now.changed(if (kotlin.math.hypot(d.x, d.y) in 0.25..20.0) o.moved(d) else o)
        parts.all { p -> p.count { c[it] } < p.size * 0.2 } && c.count { it } < c.size * 0.18
    }

    /** Uses a position set by hand; it is kept until [recalibrate]. */
    fun adopt(c: Calibration) { recalibrate(); calibration = c; manual = true }

    fun recalibrate() { calibration = null; grid = null; manual = false; occupied = false; known.clear(); last = null; before = null; beforePicture = null; empty = null; odd = 0; tries = 0; still = 0; ended = false; bares.clear() }

    /** The turn was ended by hand, so the next calm picture counts as the empty board. Darts that are still in it may be pulled later. */
    fun turnEnded() { ended = true }

    /** The dart at [at] was deleted by hand: it was none, so it must not take the place of a real one. */
    fun forget(at: Pt) { known.removeAll { it.board.dist(at) < 1 } }

    fun look(im: Img): Sight {
        var cal = calibration ?: run {
            val c = vision.calibrate(im) ?: return Sight.NoBoard
            calibration = c; grid = c; val s = Snapshot(im, c)
            last = s; before = s; empty = s; beforePicture = im; occupied = useNet && dartsIn(im, c); if (!occupied) bare(im)
            return if (occupied) Sight.Occupied else Sight.Calibrated
        }
        val g = grid ?: cal.also { grid = it }
        val now = Snapshot(im, g)
        val prev = last ?: run { last = now; before = now; empty = now; beforePicture = im; occupied = useNet && dartsIn(im, cal); if (!occupied) bare(im); return if (occupied) Sight.Occupied else Sight.Calibrated }
        last = now
        if (Change.blobs(now.changed(prev), now.w, now.h).isNotEmpty()) { still = 0; return Sight.Moving }
        if (now.isDarkAfter(before!!)) return disturbed(im, cal)
        if (ended && useNet) {
            ended = false; occupied = false; known.clear(); tries = 0; odd = 0; still = 0
            before = now; empty = now; beforePicture = im; if (!dartsIn(im, cal)) bare(im)
            return Sight.Calibrated
        }
        if (occupied) {
            if (Change.blobs(now.changed(before!!), now.w, now.h).isEmpty()) return Sight.Occupied
            val d = now.shiftSince(before!!).takeIf { kotlin.math.hypot(it.x, it.y) in 0.25..20.0 } ?: Pt(0.0, 0.0)
            cal = cal.shifted(d.x * now.step, d.y * now.step); calibration = cal; before = now; empty = now; beforePicture = im
            occupied = dartsIn(im, cal); if (!occupied) bare(im)
            return if (occupied) Sight.Occupied else Sight.Cleared
        }
        var ref = before!!; var bare = empty!!; var moved = Pt(0.0, 0.0)
        if (tuning.align && Change.changes(now, ref, bare, tuning.minCells)?.isEmpty() != true) {
            val d = now.shiftSince(ref)
            if (kotlin.math.hypot(d.x, d.y) in 0.25..20.0) { ref = ref.moved(d); moved = Pt(d.x * now.step, d.y * now.step); cal = cal.shifted(moved.x, moved.y) }
            if (before !== empty) { val e = now.shiftSince(bare); if (kotlin.math.hypot(e.x, e.y) in 0.25..20.0) bare = bare.moved(e) } else bare = ref
        }
        /** From here on this picture, with the board where it is now, is what the next one is compared with. */
        fun settle() { before = now; beforePicture = im; calibration = cal }

        if (known.isNotEmpty()) {
            val c = now.changed(bare)
            val gone = known.all { d -> d.cells.count { c[it] } < d.cells.size * 0.2 }
            val quiet = c.count { it } < c.size * 0.18
            // Looked at again after a moment of rest: the picture of the empty board may have been wrong.
            val pulled = !gone && ++still % 20 == 6 && bareAgain(now, im, known.map { it.cells })
            if (gone && quiet || pulled) {
                known.clear(); tries = 0; odd = 0; still = 0; bare(im)
                if (!manual) vision.calibrate(im)?.let { n -> if (shift(n, cal) > 2.0) cal = n }
                calibration = cal; grid = cal; val s = Snapshot(im, cal); last = s; before = s; empty = s; beforePicture = im
                return Sight.Cleared
            }
        }
        val ch = Change.changes(now, ref, bare, tuning.minCells)
        if (ch == null) return disturbed(im, cal)
        if (ch.none { Change.isLarge(it, now) }) odd = 0
        if (ch.isEmpty()) { tries = 0; settle(); if (known.isEmpty()) empty = now; return Sight.Calm }
        if (known.size >= 3) return Sight.Calm
        if (useNet && vision.comparesPictures && tuning.compare) {
            fun tipsAt(zoom: Double, at: Pt?) = vision.newTips(im, beforePicture!!, cal, moved = moved, zoom = zoom, at = at).filter { it.conf >= tuning.maybe && kotlin.math.hypot(it.board.x, it.board.y) < Board.SURFACE }
            var tips = tipsAt(1.0, null)
            if (tuning.zoom > 1 && (tips.firstOrNull()?.conf ?: 0f) < tuning.warn) {
                val u = ch[0].cells.map { it % now.w }; val v = ch[0].cells.map { it / now.w }
                val close = tipsAt(tuning.zoom, now.toImage((u.min() + u.max()) / 2.0, (v.min() + v.max()) / 2.0))
                tips = if (!tuning.blend) { if ((close.firstOrNull()?.conf ?: 0f) > (tips.firstOrNull()?.conf ?: 0f)) close else tips }
                    else (close.map { c -> Tip(c.image, c.board, (c.conf + (tips.filter { it.board.dist(c.board) < 8 }.maxOfOrNull { it.conf } ?: 0f)) / 2) } + tips.filter { o -> close.none { it.board.dist(o.board) < 8 } }.map { Tip(it.image, it.board, it.conf / 2) }).sortedByDescending { it.conf }
            }
            trace?.invoke(tips)
            val body = ch.filter { b -> !Change.isLarge(b, now) || (tips.firstOrNull()?.conf ?: 0f) >= tuning.sure }
            if (body.isEmpty()) return disturbed(im, cal)
            val cells = body.flatMap { it.cells.asList() }.toIntArray()
            // One throw brings one dart; a second one counts only if it is just as clear and somewhere else.
            val good = tips.filter { it.conf >= tuning.sure }.let { g -> g.take(1) + g.drop(1).filter { it.conf >= 0.7f && it.board.dist(g[0].board) > 15 } }
            // Without a clear tip the best guess counts only if something as large as a dart has appeared.
            val take = good.ifEmpty { if (body.any { it.cells.size >= 90 }) tips.take(1) else emptyList() }.take(3 - known.size)
            if (known.isEmpty() && take.isNotEmpty() && bareAgain(now, im, body.map { it.cells })) { settle(); empty = now; tries = 0; bare(im); return Sight.Calm }
            if (take.isEmpty()) { if (++tries >= 4) { settle(); tries = 0 }; return Sight.Calm }
            // The single-picture network places a tip more exactly once it is known which dart is meant.
            val exact = if (tuning.snapMm > 0) Change.unknown(near(im, cal, now, body, take) ?: vision.darts(im, cal, 0.05f, null), known.map { it.board }) else emptyList()
            val fresh = take.map { t ->
                val e = exact.filter { it.board.dist(t.board) < tuning.snapMm }.maxByOrNull { it.conf / (1 + it.board.dist(t.board) / 5) } ?: t
                unhide(e, t.conf, cal, body[0], now)?.let { return@map NewDart(it.board, it.image, false, t.conf, cells) }
                intoDark(e, cal, body[0], now)?.let { return@map NewDart(it.board, it.image, t.conf >= tuning.warn, t.conf, cells) }
                NewDart(e.board, e.image, t.conf >= tuning.warn, t.conf, cells)
            }
            // Two darts thrown in quick succession: the other one must be very clear and lie where the picture has changed.
            val also = if (good.isEmpty() || known.size + fresh.size >= 3) emptyList() else exact.filter { x -> x.conf >= tuning.second && fresh.none { it.board.dist(x.board) < 12 || behind(x.image, it, cal, im) } &&
                body.any { it.near(((x.image.x - now.x0) / now.step).toInt(), ((x.image.y - now.y0) / now.step).toInt(), 12) } }
                .take(3 - known.size - fresh.size).map { NewDart(it.board, it.image, true, it.conf, cells) }
            tries = 0; known += fresh + also; settle()
            return Sight.Darts(fresh + also)
        }
        val seen = if (!useNet) emptyList() else if (tuning.twice) vision.dartsTwice(im, cal, 0.05f) else vision.darts(im, cal, 0.05f, null)
        val tips = if (tuning.skipKnown) Change.unknown(seen, known.map { it.board }) else seen
        val fresh = Change.newDarts(im, cal, now, ch, tips, 3 - known.size)
        if (fresh.isEmpty() && ch.any { Change.isLarge(it, now) }) return disturbed(im, cal)
        if (fresh.isEmpty()) { if (++tries >= 4) { settle(); tries = 0 }; return Sight.Calm }
        tries = 0; known += fresh; settle()
        return Sight.Darts(fresh)
    }

    /** A person in the picture, or the camera was moved: after a while the board is located again. */
    private fun disturbed(im: Img, cal: Calibration): Sight {
        if (++odd < 12) return Sight.Moving
        odd = 0
        val n = if (manual) cal else vision.calibrate(im) ?: return Sight.NoBoard
        calibration = n; grid = n
        val s = Snapshot(im, n); last = s; before = s; empty = s; beforePicture = im
        val had = known.isNotEmpty(); known.clear() // cannot be compared any more
        occupied = useNet && dartsIn(im, n); if (!occupied) bare(im)
        return if (occupied) Sight.Occupied else if (had) Sight.Cleared else Sight.Calibrated // pulled while someone stood in the picture
    }

    /** True when [p] lies where the barrel or flight of [d] is seen: the back end of a dart is sometimes taken for a tip. */
    private fun behind(p: Pt, d: NewDart, cal: Calibration, im: Img): Boolean {
        val o = Change.outward(cal, d.board, im); val x = p.x - d.image.x; val y = p.y - d.image.y
        val c = (x * o.x + y * o.y) / maxOf(1e-9, kotlin.math.hypot(x, y))
        return c > 0.87 // within 30 degrees
    }

    /** A dark needle cannot be seen on a black field: when it seems to end right at the edge of one, it goes on into that field. */
    private fun intoDark(t: Tip, cal: Calibration, seen: Blob, now: Snapshot): Tip? {
        if (tuning.darkMm <= 0 || Board.isBlack(t.board)) return null
        val mid = now.toImage(seen.cells.map { it % now.w }.average(), seen.cells.map { it / now.w }.average()); val long = mid.dist(t.image); if (long < 1) return null
        val o = Pt((mid.x - t.image.x) / long, (mid.y - t.image.y) / long)
        for (i in 1..40) { // pixel by pixel, until too far on the board
            val p = Pt(t.image.x - o.x * i * 0.5, t.image.y - o.y * i * 0.5); val q = cal.toBoard.map(p)
            if (q.dist(t.board) > tuning.darkMm) return null
            if (Board.isBlack(q)) return Tip(p, q, t.conf)
        }
        return null
    }

    /** When the shaft disappears behind a dart already counted, the tip found is only the last visible piece: the real one lies further in. */
    private fun unhide(t: Tip, conf: Float, cal: Calibration, seen: Blob, now: Snapshot): Tip? {
        if (tuning.hiddenMm <= 0 || conf >= tuning.warn || known.isEmpty()) return null
        val mid = now.toImage(seen.cells.map { it % now.w }.average(), seen.cells.map { it / now.w }.average()); val long = mid.dist(t.image); if (long < 1) return null
        val o = Pt((mid.x - t.image.x) / long, (mid.y - t.image.y) / long); val mm = cal.toImage.map(t.board.x + 1, t.board.y).dist(cal.toImage.map(t.board))
        fun inward(d: Double) = Pt(t.image.x - o.x * d * mm, t.image.y - o.y * d * mm)
        val taken = known.map { it.cells.toHashSet() }
        fun covered(d: Double) = inward(d).let { ((it.y - now.y0) / now.step).toInt() * now.w + ((it.x - now.x0) / now.step).toInt() }.let { c -> taken.any { c in it } }
        val edge = (0..12).map { it.toDouble() }.firstOrNull { covered(it) && covered(it + 2) && covered(it + 4) } ?: return null
        return inward(edge + tuning.hiddenMm).let { Tip(it, cal.toBoard.map(it), conf) }
    }

    /** Looks only at the part that has changed, when it is small enough. */
    private fun near(im: Img, cal: Calibration, now: Snapshot, body: List<Blob>, tips: List<Tip>): List<Tip>? {
        if (!tuning.near) return null
        val at = body.flatMap { b -> val x = b.cells.map { it % now.w }; val y = b.cells.map { it / now.w }; listOf(now.toImage(x.min().toDouble(), y.min().toDouble()), now.toImage(x.max().toDouble(), y.max().toDouble())) }
        return vision.dartsNear(im, cal, at + tips.map { it.image }, 0.05f) ?: vision.dartsNear(im, cal, tips.map { it.image }, 0.05f)
    }

    private fun dartsIn(im: Img, c: Calibration) = vision.darts(im, c, 0.3f, null).isNotEmpty()

    private fun shift(a: Calibration, b: Calibration) =
        (0 until 8).maxOf { Board.polar(170.0, it * 45.0).let { p -> b.toBoard.map(a.toImage.map(p)).dist(p) } }
}
