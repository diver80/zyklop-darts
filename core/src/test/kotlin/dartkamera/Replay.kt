package dartkamera

import java.io.File

/** Plays recorded pictures of a real game through the recognition. Arguments: models, folder. */
fun main(a: Array<String>) {
    val e = Eye(Vision(loadNets(a[0])))
    e.trace = { t -> println("      " + t.filter { it.conf > 0.08 }.joinToString { "%s %.2f (%.0f,%.0f)".format(Board.score(it.board).label, it.conf, it.board.x, it.board.y) }) }
    for (f in File(a[1]).listFiles()!!.filter { it.extension == "jpg" }.sortedBy { it.name }) {
        if ("Calibrated" in f.name || "Occupied" in f.name && e.calibration == null) e.recalibrate()
        val im = loadImg(f); val before = e.calibration
        val s = (1..3).map { e.look(im) }.firstOrNull { it !is Sight.Moving && it !is Sight.Calm && it !is Sight.Occupied } ?: e.look(im)
        val move = e.calibration?.let { n -> before?.let { o -> Board.polar(170.0, 45.0).let { p -> n.toBoard.map(o.toImage.map(p)).dist(p) } } } ?: 0.0
        println("%-36s -> %s%s".format(f.name, if (s is Sight.Darts) s.darts.joinToString { "%s %.2f (%.0f,%.0f)".format(Board.score(it.board).label, it.conf, it.board.x, it.board.y) } else s.toString(), if (move > 0.3) "  moved %.1f mm".format(move) else ""))
    }
}
