package dartkamera

import kotlin.math.*

class Img(val w: Int, val h: Int, val px: IntArray)

/** A network taking a size x size RGB image (planar, 0..1) and returning its flattened first output. */
fun interface Net { fun run(input: FloatArray, size: Int): FloatArray }

/** The three replaceable networks. */
class Nets(val crossings: Net, val orientation: Net, val darts: Net)

class Box(val x: Double, val y: Double, val w: Double, val h: Double, val cls: Int, val conf: Float)
class Tip(val image: Pt, val board: Pt, val conf: Float)

/** [toBoard] maps image pixels to board millimetres, [toImage] is its inverse. */
class Calibration(val toBoard: Mat3, val points: Int, val errorMm: Double) {
    val toImage = toBoard.inv()

    /** The four outer double wire crossings used as handles: 5|20, 13|6, 17|3 and 8|11. */
    val handles get() = HANDLES.map { toImage.map(Board.polar(Board.DOUBLE_OUT, it)) }

    /** Same board position with the 20 moved clockwise by [segments]. */
    fun turned(segments: Int) = Calibration(Mat3.rotation(-18.0 * segments) * toBoard, 0, 0.0)

    companion object {
        private val HANDLES = listOf(-9.0, 81.0, 171.0, 261.0)

        /** null when the four points do not form a convex, unmirrored quadrilateral. */
        fun fromHandles(p: List<Pt>): Calibration? {
            for (i in 0..3) {
                val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
                if ((b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) < 100) return null
            }
            return Fit.homography(p, HANDLES.map { Board.polar(Board.DOUBLE_OUT, it) })?.let { Calibration(it, 0, 0.0) }
        }

        /** A face-on board at [x], [y] as a starting point for setting the position by hand. */
        fun circle(x: Double, y: Double, radius: Double) =
            fromHandles(HANDLES.map { Board.polar(radius, it).let { p -> Pt(x + p.x, y + p.y) } })
    }
}

class Vision(private val nets: Nets) {
    private class View(val x0: Double, val y0: Double, val scale: Double, val input: FloatArray)

    private fun letterbox(im: Img, size: Int, x0: Double, y0: Double, w: Double, h: Double): View {
        val s = size / max(w, h)
        val ox = x0 - (size / s - w) / 2; val oy = y0 - (size / s - h) / 2
        return View(ox, oy, s, sample(im, size) { u, v -> Pt(ox + u / s, oy + v / s) })
    }

    private inline fun sample(im: Img, size: Int, at: (Double, Double) -> Pt): FloatArray {
        val out = FloatArray(3 * size * size); val n = size * size
        val w = im.w; val h = im.h; val px = im.px
        for (v in 0 until size) for (u in 0 until size) {
            val p = at(u + 0.5, v + 0.5)
            val fx = p.x - 0.5; val fy = p.y - 0.5
            val i = v * size + u
            if (!(fx >= -0.5 && fy >= -0.5 && fx <= w - 0.5 && fy <= h - 0.5)) {
                out[i] = GRAY; out[n + i] = GRAY; out[2 * n + i] = GRAY; continue
            }
            val xa = fx.toInt().coerceIn(0, w - 1); val ya = fy.toInt().coerceIn(0, h - 1)
            val xb = min(xa + 1, w - 1); val yb = min(ya + 1, h - 1)
            val ax = (fx - xa).toFloat().coerceIn(0f, 1f); val ay = (fy - ya).toFloat().coerceIn(0f, 1f)
            val a = px[ya * w + xa]; val b = px[ya * w + xb]; val c = px[yb * w + xa]; val d = px[yb * w + xb]
            val wa = (1 - ax) * (1 - ay) / 255f; val wb = ax * (1 - ay) / 255f
            val wc = (1 - ax) * ay / 255f; val wd = ax * ay / 255f
            out[i] = (a shr 16 and 255) * wa + (b shr 16 and 255) * wb + (c shr 16 and 255) * wc + (d shr 16 and 255) * wd
            out[n + i] = (a shr 8 and 255) * wa + (b shr 8 and 255) * wb + (c shr 8 and 255) * wc + (d shr 8 and 255) * wd
            out[2 * n + i] = (a and 255) * wa + (b and 255) * wb + (c and 255) * wc + (d and 255) * wd
        }
        return out
    }

    private fun boxes(out: FloatArray, classes: Int, v: View, minConf: Float): List<Box> {
        val n = out.size / (4 + classes)
        val all = ArrayList<Box>()
        for (i in 0 until n) {
            var c = 0
            for (k in 1 until classes) if (out[(4 + k) * n + i] > out[(4 + c) * n + i]) c = k
            val conf = out[(4 + c) * n + i]
            if (conf >= minConf) all += Box(v.x0 + out[i] / v.scale, v.y0 + out[n + i] / v.scale,
                out[2 * n + i] / v.scale, out[3 * n + i] / v.scale, c, conf)
        }
        all.sortByDescending { it.conf }
        val keep = ArrayList<Box>()
        for (b in all) if (keep.none { it.cls == b.cls && iou(it, b) > 0.5 }) keep += b
        return keep
    }

    private fun iou(a: Box, b: Box): Double {
        val iw = min(a.x + a.w / 2, b.x + b.w / 2) - max(a.x - a.w / 2, b.x - b.w / 2)
        val ih = min(a.y + a.h / 2, b.y + b.h / 2) - max(a.y - a.h / 2, b.y - b.h / 2)
        if (iw <= 0 || ih <= 0) return 0.0
        return iw * ih / (a.w * a.h + b.w * b.h - iw * ih)
    }

    fun calibrate(im: Img): Calibration? {
        val v = letterbox(im, 960, 0.0, 0.0, im.w.toDouble(), im.h.toDouble())
        val found = boxes(nets.crossings.run(v.input, 960), 5, v, 0.25f)
        val bull = found.firstOrNull { it.cls == 0 }?.let { Pt(it.x, it.y) } ?: return null
        val e = Fit.ellipse(found.filter { it.cls == 1 }.map { Pt(it.x, it.y) }) ?: return null
        var toBoard = Fit.fromEllipse(e, bull, Board.DOUBLE_OUT) ?: return null
        val marks = found.filter { it.cls > 0 }.map { Pt(it.x, it.y) to RADII[it.cls] }

        // Turn the board so that the radial wires lie at 9 + 18k degrees.
        var s = 0.0; var c = 0.0
        for ((p, _) in marks) { val b = toBoard.map(p); val a = 20 * atan2(b.x, -b.y); s += sin(a); c += cos(a) }
        toBoard = Mat3.rotation(-(Math.toDegrees(atan2(s, c)) - 180) / 20) * toBoard

        var used = 0; var err = 99.0
        for (gate in doubleArrayOf(14.0, 8.0, 5.0, 4.0)) {
            val from = ArrayList<Pt>(); val to = ArrayList<Pt>()
            for ((p, r) in marks) {
                val b = toBoard.map(p)
                val k = floor(Math.toDegrees(atan2(b.x, -b.y)) / 18)
                val want = Board.polar(r, 9 + 18 * k)
                if (b.dist(want) < gate) { from += p; to += want }
            }
            if (toBoard.map(bull).let { hypot(it.x, it.y) } < gate) { from += bull; to += Pt(0.0, 0.0) }
            if (from.size < 20) return null
            toBoard = Fit.homography(from, to) ?: return null
            used = from.size
            err = from.indices.sumOf { toBoard.map(from[it]).dist(to[it]) } / used
        }
        if (err > 3.0) return null

        // Start from "up in the image is up on the board", then ask the network where the 20 is.
        val up = toBoard.inv().map(0.0, 0.0).let { toBoard.map(it.x, it.y - 1) }
        toBoard = Mat3.rotation(-18.0 * (Math.toDegrees(atan2(up.x, -up.y)) / 18).roundToInt()) * toBoard
        val inv = toBoard.inv(); val mm = 2 * 1.6 * Board.DOUBLE_OUT / 512
        val o = nets.orientation.run(sample(im, 512) { x, y -> inv.map((x - 256) * mm, (y - 256) * mm) }, 512)
        val k = o.indices.maxByOrNull { o[it] }!!
        return Calibration(Mat3.rotation(-18.0 * k) * toBoard, used, err)
    }

    /** Dart tips in the image. [crop] zooms into the board, otherwise the whole picture is used. */
    fun darts(im: Img, cal: Calibration, minConf: Float = 0.3f, crop: Double? = 1.5): List<Tip> {
        var x0 = 0.0; var y0 = 0.0; var x1 = im.w.toDouble(); var y1 = im.h.toDouble()
        if (crop != null) {
            val ring = (0 until 36).map { cal.toImage.map(Board.polar(Board.DOUBLE_OUT * crop, it * 10.0)) }
            x0 = max(x0, ring.minOf { it.x }); x1 = min(x1, ring.maxOf { it.x })
            y0 = max(y0, ring.minOf { it.y }); y1 = min(y1, ring.maxOf { it.y })
            if (x1 - x0 < 50 || y1 - y0 < 50) return emptyList()
        }
        val v = letterbox(im, 1280, x0, y0, x1 - x0, y1 - y0)
        return boxes(nets.darts.run(v.input, 1280), 1, v, minConf)
            .map { Pt(it.x, it.y).let { p -> Tip(p, cal.toBoard.map(p), it.conf) } }
            .filter { hypot(it.board.x, it.board.y) < Board.SURFACE }
    }

    private companion object {
        const val GRAY = 114 / 255f
        val RADII = doubleArrayOf(0.0, Board.DOUBLE_OUT, Board.DOUBLE_IN, Board.TREBLE_OUT, Board.TREBLE_IN)
    }
}
