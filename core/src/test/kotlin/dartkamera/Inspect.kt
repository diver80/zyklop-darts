package dartkamera

import java.io.File

/** Shows why a turn was not recognised: share of changed cells, objects and tips. Arguments: models, then first pictures (throw-0-...). */
fun main(a: Array<String>) {
    val v = Vision(loadNets(a[0]))
    for (p in a.drop(1)) {
        val f = File(p); val im0 = loadImg(f); val cal = v.calibrate(im0)!!; var b = Snapshot(im0, cal); val e = b
        for (n in 1..3) {
            val im = loadImg(File(f.parentFile, f.name.replace("throw-0", "throw-$n"))); val s = Snapshot(im, cal); val d = s.changed(b)
            val c2 = v.calibrate(im); val move = c2?.let { c -> (0 until 8).maxOf { k -> Board.polar(170.0, k * 45.0).let { q -> c.toBoard.map(cal.toImage.map(q)).dist(q) } } }
            println("${f.name} $n geändert=%.1f%% groß=%s verschoben=%.1fmm tips=%s".format(100.0 * d.count { it } / d.size, Change.blobs(d, s.w, s.h).take(4).map { "%.1f%%".format(100.0 * it.cells.size / d.size) }, move ?: -1.0,
                v.darts(im, cal, 0.05f, null).map { Board.score(it.board).label + "@%.2f".format(it.conf) }))
            b = s
        }
    }
}
