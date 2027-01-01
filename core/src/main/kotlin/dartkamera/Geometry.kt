package dartkamera

import kotlin.math.*

/** 3x3 projective map, row major. */
class Mat3(val m: DoubleArray) {
    fun map(x: Double, y: Double): Pt {
        val w = m[6] * x + m[7] * y + m[8]
        return Pt((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w)
    }
    fun map(p: Pt) = map(p.x, p.y)
    operator fun times(o: Mat3) = Mat3(DoubleArray(9) { i ->
        val r = i / 3; val c = i % 3
        m[r * 3] * o.m[c] + m[r * 3 + 1] * o.m[3 + c] + m[r * 3 + 2] * o.m[6 + c]
    })
    fun t() = Mat3(DoubleArray(9) { m[(it % 3) * 3 + it / 3] })
    fun inv(): Mat3 {
        val a = m
        val c = doubleArrayOf(
            a[4] * a[8] - a[5] * a[7], a[2] * a[7] - a[1] * a[8], a[1] * a[5] - a[2] * a[4],
            a[5] * a[6] - a[3] * a[8], a[0] * a[8] - a[2] * a[6], a[2] * a[3] - a[0] * a[5],
            a[3] * a[7] - a[4] * a[6], a[1] * a[6] - a[0] * a[7], a[0] * a[4] - a[1] * a[3])
        val d = a[0] * c[0] + a[1] * c[3] + a[2] * c[6]
        return Mat3(DoubleArray(9) { c[it] / d })
    }
    companion object {
        fun rotation(deg: Double): Mat3 { // clockwise on screen (y down)
            val c = cos(Math.toRadians(deg)); val s = sin(Math.toRadians(deg))
            return Mat3(doubleArrayOf(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0))
        }
    }
}

object Fit {
    /** Solves a square system by Gaussian elimination; null when singular. */
    fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        for (c in 0 until n) {
            val p = (c until n).maxByOrNull { abs(a[it][c]) }!!
            if (abs(a[p][c]) < 1e-12) return null
            val ta = a[p]; a[p] = a[c]; a[c] = ta
            val tb = b[p]; b[p] = b[c]; b[c] = tb
            for (r in c + 1 until n) {
                val f = a[r][c] / a[c][c]
                for (k in c until n) a[r][k] -= f * a[c][k]
                b[r] -= f * b[c]
            }
        }
        for (r in n - 1 downTo 0) {
            for (k in r + 1 until n) b[r] -= a[r][k] * b[k]
            b[r] /= a[r][r]
        }
        return b
    }

    fun leastSquares(rows: List<DoubleArray>, rhs: DoubleArray): DoubleArray? {
        val n = rows[0].size
        val a = Array(n) { DoubleArray(n) }; val b = DoubleArray(n)
        rows.forEachIndexed { k, r ->
            for (i in 0 until n) { b[i] += r[i] * rhs[k]; for (j in 0 until n) a[i][j] += r[i] * r[j] }
        }
        return solve(a, b)
    }

    private fun normalizer(p: List<Pt>): Mat3 {
        val cx = p.sumOf { it.x } / p.size; val cy = p.sumOf { it.y } / p.size
        val s = 1.0 / max(1e-9, p.sumOf { hypot(it.x - cx, it.y - cy) } / p.size)
        return Mat3(doubleArrayOf(s, 0.0, -s * cx, 0.0, s, -s * cy, 0.0, 0.0, 1.0))
    }

    /** Projective map taking [from] to [to] in the least-squares sense. */
    fun homography(from: List<Pt>, to: List<Pt>): Mat3? {
        if (from.size < 4) return null
        val na = normalizer(from); val nb = normalizer(to)
        val rows = ArrayList<DoubleArray>(); val rhs = ArrayList<Double>()
        for (i in from.indices) {
            val p = na.map(from[i]); val q = nb.map(to[i])
            rows += doubleArrayOf(p.x, p.y, 1.0, 0.0, 0.0, 0.0, -q.x * p.x, -q.x * p.y); rhs += q.x
            rows += doubleArrayOf(0.0, 0.0, 0.0, p.x, p.y, 1.0, -q.y * p.x, -q.y * p.y); rhs += q.y
        }
        val h = leastSquares(rows, rhs.toDoubleArray()) ?: return null
        return nb.inv() * Mat3(h + 1.0) * na
    }

    /** Ellipse through [pts] as a symmetric matrix, tolerant of a few wrong points. */
    fun ellipse(pts: List<Pt>): Mat3? {
        if (pts.size < 6) return null
        val n = normalizer(pts)
        val q = pts.map(n::map)
        fun row(p: Pt) = doubleArrayOf(p.x * p.x, p.x * p.y, p.y * p.y, p.x, p.y)
        fun fit(s: List<Pt>) = leastSquares(s.map(::row), DoubleArray(s.size) { 1.0 })
            ?.takeIf { 4 * it[0] * it[2] - it[1] * it[1] > 1e-6 && it[0] > 0 }
        fun err(c: DoubleArray, p: Pt): Double {
            val r = row(p); val v = r.indices.sumOf { r[it] * c[it] } - 1
            return abs(v) / max(1e-9, hypot(2 * c[0] * p.x + c[1] * p.y + c[3], c[1] * p.x + 2 * c[2] * p.y + c[4]))
        }
        val rnd = java.util.Random(7)
        var best: List<Pt> = emptyList()
        repeat(150) {
            val s = q.indices.toMutableList().also { l -> java.util.Collections.shuffle(l, rnd) }.take(5).map { q[it] }
            val c = fit(s) ?: return@repeat
            val inl = q.filter { err(c, it) < 0.025 }
            if (inl.size > best.size) best = inl
        }
        if (best.size < 6) return null
        val c = fit(best) ?: return null
        val e = Mat3(doubleArrayOf(c[0], c[1] / 2, c[3] / 2, c[1] / 2, c[2], c[4] / 2, c[3] / 2, c[4] / 2, -1.0))
        return n.t() * e * n
    }

    /**
     * Image -> board map from the outer double ellipse and the image of the bull, up to rotation: the polar
     * line of the centre is the vanishing line, and after removing it the ellipse is stretched to a circle.
     */
    fun fromEllipse(e: Mat3, bull: Pt, radius: Double): Mat3? {
        val m = e.m
        val l = DoubleArray(3) { m[it * 3] * bull.x + m[it * 3 + 1] * bull.y + m[it * 3 + 2] }
        val lp = l[0] * bull.x + l[1] * bull.y + l[2]
        if (abs(lp) < 1e-12) return null
        val a = Mat3(doubleArrayOf(1.0, 0.0, -bull.x, 0.0, 1.0, -bull.y, l[0] / lp, l[1] / lp, l[2] / lp))
        val ai = a.inv(); val c = (ai.t() * e * ai).m
        val s00 = -c[0] / c[8]; val s01 = -c[1] / c[8]; val s11 = -c[4] / c[8]
        if (s00 <= 0 || s00 * s11 - s01 * s01 <= 0) return null
        val l00 = sqrt(s00); val l10 = s01 / l00; val l11 = sqrt(s11 - l10 * l10)
        return Mat3(doubleArrayOf(radius * l00, radius * l10, 0.0, 0.0, radius * l11, 0.0, 0.0, 0.0, 1.0)) * a
    }
}
