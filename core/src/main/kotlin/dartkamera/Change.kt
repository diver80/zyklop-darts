package dartkamera

import java.lang.ref.WeakReference
import kotlin.math.*

/** A newly arrived dart. [sure] is false when only the picture change, not the network, gave the tip. */
class NewDart(val board: Pt, val image: Pt, val sure: Boolean, val conf: Float, val cells: IntArray)

/** Brightness-normalised view of the board area on a fixed grid, used to compare pictures of a fixed camera. */
class Snapshot private constructor(val x0: Double, val y0: Double, val step: Double, val w: Int, val h: Int, val rgb: FloatArray) {
    companion object { operator fun invoke(im: Img, cal: Calibration): Snapshot {
        val ring = (0 until 36).map { cal.toImage.map(Board.polar(Board.DOUBLE_OUT * 1.6, it * 10.0)) }
        val x0 = max(0.0, ring.minOf { it.x }); val y0 = max(0.0, ring.minOf { it.y })
        val x1 = min(im.w - 1.0, ring.maxOf { it.x }); val y1 = min(im.h - 1.0, ring.maxOf { it.y })
        val step = max(1.0, max(x1 - x0, y1 - y0) / 640)
        val w = max(1, ((x1 - x0) / step).toInt()); val h = max(1, ((y1 - y0) / step).toInt())
        val rgb = FloatArray(w * h * 3)
        val r = max(1, (step / 2).roundToInt())
        for (v in 0 until h) for (u in 0 until w) {
            val cx = (x0 + (u + 0.5) * step).toInt(); val cy = (y0 + (v + 0.5) * step).toInt()
            var a = 0; var b = 0; var c = 0; var n = 0
            for (y in max(0, cy - r)..min(im.h - 1, cy + r)) for (x in max(0, cx - r)..min(im.w - 1, cx + r)) {
                val p = im.px[y * im.w + x]; a += p shr 16 and 255; b += p shr 8 and 255; c += p and 255; n++
            }
            val i = (v * w + u) * 3
            rgb[i] = a.toFloat() / n; rgb[i + 1] = b.toFloat() / n; rgb[i + 2] = c.toFloat() / n
        }
        return Snapshot(x0, y0, step, w, h, rgb)
    } }

    private class Gray(val w: Int, val h: Int, val v: FloatArray) {
        fun half(): Gray { val a = w / 2; val b = h / 2; return Gray(a, b, FloatArray(a * b) { val x = it % a * 2; val y = it / a * 2; (v[y * w + x] + v[y * w + x + 1] + v[(y + 1) * w + x] + v[(y + 1) * w + x + 1]) / 4 }) }
    }
    private val gray by lazy { var g = Gray(w, h, FloatArray(w * h) { (rgb[it * 3] + rgb[it * 3 + 1] + rgb[it * 3 + 2]) / 3 }); List(4) { k -> if (k > 0) g = g.half(); g } }

    private val light by lazy { rgb.average() }
    /** The light is off or something covers the lens: such a picture looks empty without being it. */
    fun isDarkAfter(o: Snapshot) = light < o.light * 0.4

    /** How far, in cells, the scene has moved since [o]: a board shaken by a dart, or a phone that was touched. */
    fun shiftSince(o: Snapshot): Pt {
        if (o.w != w || o.h != h) return Pt(0.0, 0.0)
        var sx = 0.0; var sy = 0.0
        for (k in 3 downTo 1) {
            val a = gray[k]; val b = o.gray[k]; sx *= if (k == 3) 1.0 else 2.0; sy *= if (k == 3) 1.0 else 2.0
            val gain = a.v.average() / max(1.0, b.v.average()); val jump = 1
            for (round in 1..8) {
                var xx = 0.0; var xy = 0.0; var yy = 0.0; var xe = 0.0; var ye = 0.0
                for (y in 2 until a.h - 2 step jump) for (x in 2 until a.w - 2 step jump) {
                    val u = x - sx; val v = y - sy; val iu = floor(u).toInt(); val iv = floor(v).toInt()
                    if (iu < 1 || iv < 1 || iu > a.w - 3 || iv > a.h - 3) continue
                    val fx = u - iu; val fy = v - iv; val i = iv * a.w + iu; val m = b.v
                    fun at(j: Int) = (m[j] * (1 - fx) + m[j + 1] * fx) * (1 - fy) + (m[j + a.w] * (1 - fx) + m[j + a.w + 1] * fx) * fy
                    val e = a.v[y * a.w + x] - at(i) * gain
                    if (abs(e) > 45) continue // a dart or a hand, not the board
                    val gx = (at(i + 1) - at(i - 1)) / 2; val gy = (m[i + a.w] - m[i - a.w]) / 2.0
                    xx += gx * gx; xy += gx * gy; yy += gy * gy; xe += gx * e; ye += gy * e
                }
                val det = xx * yy - xy * xy; if (det < 1e-3) return Pt(0.0, 0.0)
                val dx = (yy * xe - xy * ye) / det; val dy = (xx * ye - xy * xe) / det; sx -= dx; sy -= dy
                if (abs(dx) + abs(dy) < 0.02) break
            }
        }
        return Pt(sx * 2, sy * 2)
    }

    /** This picture as it would look after moving by [d] cells. */
    fun moved(d: Pt): Snapshot {
        val out = FloatArray(rgb.size)
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x - d.x).coerceIn(0.0, w - 1.001); val v = (y - d.y).coerceIn(0.0, h - 1.001); val iu = min(u.toInt(), w - 2); val iv = min(v.toInt(), h - 2)
            val fx = (u - iu).toFloat(); val fy = (v - iv).toFloat(); val i = (iv * w + iu) * 3; val r = w * 3
            for (c in 0..2) out[(y * w + x) * 3 + c] = (rgb[i + c] * (1 - fx) + rgb[i + 3 + c] * fx) * (1 - fy) + (rgb[i + r + c] * (1 - fx) + rgb[i + r + 3 + c] * fx) * fy
        }
        return Snapshot(x0, y0, step, w, h, out)
    }

    fun toImage(u: Double, v: Double) = Pt(x0 + (u + 0.5) * step, y0 + (v + 0.5) * step)

    private inline fun median(n: Int, of: (Int) -> Float): Float { val q = FloatArray((n + 6) / 7); for (i in q.indices) q[i] = of(i * 7); q.sort(); return q[q.size / 2] }

    private var comparedWith = WeakReference<Snapshot>(null)
    private var difference = BooleanArray(0)

    /** Cells that differ from [o] after removing a global brightness change. Not to be written to. */
    fun changed(o: Snapshot): BooleanArray {
        if (comparedWith.get() !== o) { difference = compare(o); comparedWith = WeakReference(o) } // while nothing happens, the same two are compared again and again
        return difference
    }

    private fun compare(o: Snapshot): BooleanArray {
        val n = w * h; val out = BooleanArray(n)
        if (o.w != w || o.h != h) { out.fill(true); return out }
        val gain = FloatArray(3) { k ->
            median(n) { (rgb[it * 3 + k] + 8) / (o.rgb[it * 3 + k] + 8) }
        }
        val d = FloatArray(n); val a = o.rgb
        for (i in 0 until n) { val j = i * 3
            d[i] = max(abs(rgb[j] - (a[j] + 8) * gain[0] + 8), max(abs(rgb[j + 1] - (a[j + 1] + 8) * gain[1] + 8), abs(rgb[j + 2] - (a[j + 2] + 8) * gain[2] + 8))) }
        val t = max(20f, median(n) { d[it] } * 6)
        for (i in 0 until n) out[i] = d[i] > t
        return out
    }
}

class Blob(val cells: IntArray, private val w: Int) {
    private val set = cells.toHashSet()
    fun near(u: Int, v: Int, r: Int): Boolean {
        for (y in v - r..v + r) for (x in max(0, u - r)..min(w - 1, u + r)) if (y * w + x in set) return true
        return false
    }
}

object Change {
    /** Larger than a dart usually looks: a near flight, or a hand. Only a tip found by the network can tell. */
    fun isLarge(b: Blob, s: Snapshot) = b.cells.size > s.w * s.h * 0.035

    /** Groups changed cells into objects, ignoring hairlines along wires and joining small gaps. */
    fun blobs(mask: BooleanArray, w: Int, h: Int, minCells: Int = 45): List<Blob> {
        val solid = BooleanArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            var c = 0
            if (mask[y * w + x]) for (dy in -1..1) for (dx in -1..1) if (mask[(y + dy) * w + x + dx]) c++
            solid[y * w + x] = c >= 5
        }
        val seen = BooleanArray(w * h); val out = ArrayList<Blob>(); val q = IntArray(w * h)
        for (s in solid.indices) if (solid[s] && !seen[s]) {
            var a = 0; var b = 0; q[b++] = s; seen[s] = true
            while (a < b) {
                val i = q[a++]; val x = i % w; val y = i / w
                for (ny in max(0, y - 4)..min(h - 1, y + 4)) for (nx in max(0, x - 4)..min(w - 1, x + 4)) {
                    val j = ny * w + nx
                    if (solid[j] && !seen[j]) { seen[j] = true; q[b++] = j }
                }
            }
            if (b >= minCells) out += Blob(q.copyOf(b), w)
        }
        return out.sortedByDescending { it.cells.size }
    }

    /** Image direction in which something sticking out of the board at [p] (mm) points. */
    fun outward(cal: Calibration, p: Pt, im: Img): Pt {
        val cx = im.w / 2.0; val cy = im.h / 2.0
        val m = (Mat3(doubleArrayOf(1.0, 0.0, -cx, 0.0, 1.0, -cy, 0.0, 0.0, 1.0)) * cal.toImage).m
        val a1 = m[0] * m[0] + m[3] * m[3]; val a2 = m[1] * m[1] + m[4] * m[4]; val x = m[0] * m[1] + m[3] * m[4]
        val big = max(im.w, im.h).toDouble()
        val q = -(x * m[6] * m[7] + (a1 - a2) * (m[6] * m[6] - m[7] * m[7])) / (x * x + (a1 - a2) * (a1 - a2) + 1e-12)
        val f = if (q > 0) (1 / sqrt(q)).takeIf { it in 0.5 * big..2.5 * big } ?: (0.8 * big) else 0.8 * big
        val sign = if (m[8] < 0) -1 else 1
        val r1 = doubleArrayOf(m[0] / f * sign, m[3] / f * sign, m[6] * sign); val r2 = doubleArrayOf(m[1] / f * sign, m[4] / f * sign, m[7] * sign)
        val t = doubleArrayOf(m[2] / f * sign, m[5] / f * sign, m[8] * sign)
        val s = sqrt(r1.sumOf { it * it } * r2.sumOf { it * it }).let { 1 / sqrt(it) }
        val r3 = doubleArrayOf((r1[1] * r2[2] - r1[2] * r2[1]) * s, (r1[2] * r2[0] - r1[0] * r2[2]) * s, (r1[0] * r2[1] - r1[1] * r2[0]) * s)
        fun at(z: Double): Pt { val c = DoubleArray(3) { r1[it] * p.x + r2[it] * p.y + t[it] - z * r3[it] }; return Pt(f * c[0] / c[2], f * c[1] / c[2]) }
        val a = at(0.0); val b = at(60.0); val l = max(1e-9, a.dist(b))
        return Pt((b.x - a.x) / l, (b.y - a.y) / l)
    }

    /** null when the scene is not comparable (a hand, a person, a moved camera). */
    fun changes(now: Snapshot, before: Snapshot, empty: Snapshot, minCells: Int = 45): List<Blob>? {
        val a = now.changed(before); val b = now.changed(empty)
        if (a.count { it } > a.size * 0.18) return null
        val found = blobs(BooleanArray(a.size) { a[it] && b[it] }, now.w, now.h, minCells)
        return found.takeIf { f -> f.none { it.cells.size > a.size * 0.12 } }
    }

    /** Removes the tips that belong to darts already counted, one tip for each dart. */
    fun unknown(tips: List<Tip>, known: List<Pt>, mm: Double = 7.0): List<Tip> {
        val left = tips.toMutableList()
        val pairs = known.flatMap { k -> tips.filter { it.board.dist(k) < mm }.map { k to it } }.sortedBy { (k, t) -> t.board.dist(k) }
        val done = HashSet<Pt>()
        for ((k, t) in pairs) if (k !in done && t in left) { done += k; left -= t }
        return left
    }

    fun newDarts(im: Img, cal: Calibration, now: Snapshot, blobs: List<Blob>, tips: List<Tip>, max: Int): List<NewDart> {
        val out = ArrayList<NewDart>()
        for (b in blobs) {
            val cx = b.cells.sumOf { it % now.w }.toDouble() / b.cells.size; val cy = b.cells.sumOf { it / now.w }.toDouble() / b.cells.size
            val dir = outward(cal, cal.toBoard.map(now.toImage(cx, cy)), im)
            val along = b.cells.map { (it % now.w - cx) * dir.x + (it / now.w - cy) * dir.y }.sorted()
            val lo = along[along.size / 50]; val len = max(1.0, along.last() - lo)
            val small = b.cells.size < 45
            val best = tips.mapNotNull { t ->
                if (small && t.conf < 0.3f) return@mapNotNull null
                val u = (t.image.x - now.x0) / now.step - 0.5; val v = (t.image.y - now.y0) / now.step - 0.5
                if (!b.near(u.roundToInt(), v.roundToInt(), 7)) return@mapNotNull null
                val k = (((u - cx) * dir.x + (v - cy) * dir.y - lo) / len).coerceIn(0.0, 1.0)
                if (small) t to t.conf.toDouble() else if (k > 0.6) null else t to t.conf * (1 - k)
            }.maxByOrNull { it.second }?.first
            if (best != null && out.any { it.board.dist(best.board) < 10 }) continue // one dart seen as two pieces
            if (best != null && isLarge(b, now) && best.conf < 0.3f) continue
            if (best != null) { out += NewDart(best.board, best.image, best.conf >= 0.15f, best.conf, b.cells); continue }
            if (isLarge(b, now)) continue
            val end = b.cells.filter { (it % now.w - cx) * dir.x + (it / now.w - cy) * dir.y <= lo + len * 0.04 }
            val p = now.toImage(end.sumOf { it % now.w }.toDouble() / end.size, end.sumOf { it / now.w }.toDouble() / end.size)
            val q = cal.toBoard.map(p)
            if (hypot(q.x, q.y) < Board.SURFACE && b.cells.size >= 90) out += NewDart(q, p, false, 0f, b.cells)
        }
        // One throw changes one place: shadows and split flights must not become extra darts.
        val sure = out.filter { it.sure }
        return if (sure.isNotEmpty()) sure.take(max) else out.take(min(1, max))
    }
}
