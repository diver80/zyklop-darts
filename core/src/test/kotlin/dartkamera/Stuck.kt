package dartkamera

import java.io.File
import kotlin.math.abs

/** A dart that was not noticed stays in the board when the others are pulled. Arguments: models, pictures of the empty board, one dart, two darts. */
fun main(a: Array<String>) {
    val (e, one, two) = a.drop(1).map { loadImg(File(it)) }
    fun far(p: Int, q: Int) = abs((p shr 16 and 255) - (q shr 16 and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) + abs((p and 255) - (q and 255)) > 40
    val mask = BooleanArray(e.px.size) { far(e.px[it], one.px[it]) }; val wide = BooleanArray(mask.size)
    for (y in 4 until e.h - 4) for (x in 4 until e.w - 4) if (mask[y * e.w + x]) for (v in -4..4) for (u in -4..4) wide[(y + v) * e.w + x + u] = true
    val second = Img(e.w, e.h, IntArray(e.px.size) { if (wide[it]) e.px[it] else two.px[it] })
    fun Sight.text() = if (this is Sight.Darts) darts.joinToString { "%s %.2f".format(Board.score(it.board).label, it.conf) } else toString()
    for (byHand in listOf(false, true)) {
        println(if (byHand) "-- mit Weiter" else "-- ohne Weiter"); val eye = Eye(Vision(loadNets(a[0])))
        fun show(n: String, im: Img, times: Int) = println("%-34s %s".format(n, (1..times).map { eye.look(im).text() }.let { l -> l.fold(listOf<Pair<String, Int>>()) { r, s -> if (r.lastOrNull()?.first == s) r.dropLast(1) + (s to r.last().second + 1) else r + (s to 1) } }.joinToString { "${it.first} x${it.second}" }))
        show("leer", e, 3); show("Dart 1", one, 3)
        show("Dart 1 raus, unbemerkter bleibt", second, 4)
        show("auch der raus", e, 4); if (byHand) eye.turnEnded()
        show("leer", e, 30); show("neuer Wurf", one, 6)
    }
    println("-- Weiter, bevor gezogen wird"); val eye = Eye(Vision(loadNets(a[0])))
    for ((n, im, k) in listOf(Triple("leer", e, 3), Triple("Dart 1", one, 3), Triple("Weiter, Dart steckt noch", one, 4), Triple("gezogen", e, 30), Triple("neuer Wurf, gleiche Stelle", one, 4), Triple("zweiter Dart", two, 4))) {
        if ("Weiter" in n) eye.turnEnded(); println("%-34s %s".format(n, (1..k).map { eye.look(im).text() }.distinct()))
    }
}
