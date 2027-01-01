package dartkamera

import kotlin.math.*

/** Board coordinates are millimetres from the bull, x right, y DOWN, with the 20 at the top. */
data class Pt(val x: Double, val y: Double) {
    fun dist(o: Pt) = hypot(x - o.x, y - o.y)
}

data class Hit(val segment: Int, val mult: Int, val pos: Pt? = null) {
    val score get() = segment * mult
    val isDouble get() = mult == 2
    val label get() = when {
        score == 0 -> "0"
        segment == 25 -> if (mult == 2) "BULL" else "25"
        else -> arrayOf("", "", "D", "T")[mult] + segment
    }
    companion object {
        val MISS = Hit(0, 0)

        /** Typed by hand: "20", "d18", "T 20", "25", "50" or "bull", and "0" for a miss. */
        fun parse(text: String): Hit? {
            val s = text.filter { !it.isWhitespace() }.uppercase()
            if (s == "0" || s == "M") return MISS
            if (s == "50" || s == "BULL" || s == "B") return Hit(25, 2)
            val (m, n) = Regex("([DT]?)(\\d{1,2})").matchEntire(s)?.destructured ?: return null
            val mult = when (m) { "D" -> 2; "T" -> 3; else -> 1 }; val seg = n.toInt()
            return if (seg in 1..20 || seg == 25 && mult < 3) Hit(seg, mult) else null
        }
    }
}

object Board {
    val ORDER = intArrayOf(20, 1, 18, 4, 13, 6, 10, 15, 2, 17, 3, 19, 7, 16, 8, 11, 14, 9, 12, 5)
    const val DOUBLE_OUT = 170.0
    const val DOUBLE_IN = 160.0
    const val TREBLE_OUT = 107.0
    const val TREBLE_IN = 97.0
    const val BULL_OUT = 17.0
    const val BULL_IN = 7.0
    const val SURFACE = 225.0

    fun score(p: Pt): Hit {
        val r = hypot(p.x, p.y)
        if (r <= BULL_IN) return Hit(25, 2, p)
        if (r <= BULL_OUT) return Hit(25, 1, p)
        if (r > DOUBLE_OUT) return Hit(0, 0, p)
        val deg = Math.toDegrees(atan2(p.x, -p.y))
        val seg = ORDER[Math.floorMod((deg / 18).roundToInt(), 20)]
        val m = if (r >= DOUBLE_IN) 2 else if (r in TREBLE_IN..TREBLE_OUT) 3 else 1
        return Hit(seg, m, p)
    }

    /** Large single fields of 20, 18, 13 and so on. */
    fun isBlack(p: Pt) = score(p).let { it.mult == 1 && it.segment != 25 && ORDER.indexOf(it.segment) % 2 == 0 }

    fun polar(r: Double, deg: Double) = Pt(r * sin(Math.toRadians(deg)), -r * cos(Math.toRadians(deg)))
}
