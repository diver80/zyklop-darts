package dartkamera

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private class Case(val group: String, val file: File, val truth: List<Hit>)

/** Each network runs once per photo and crop; thresholds are then compared on the same detections. */
fun main(a: Array<String>) {
    val cases = ArrayList<Case>()
    File(a[0]).walk().filter { it.name.startsWith("throw-") && it.extension == "jpg" }.forEach { f ->
        val n = f.name.split("-")[1].toInt()
        val truth = Regex("segment: (\\d+)\\s+multiplier: (\\d+)\\s+score: \\d+\\s+board_position:\\s+x: (\\S+)\\s+y: (\\S+)")
            .findAll(File(f.parentFile, "data.yaml").readText().substringAfter("dart_throws:")).take(n)
            .map { m -> val g = m.groupValues; Hit(g[1].toInt(), g[2].toInt(), Pt(g[3].toDouble() * 170, -g[4].toDouble() * 170)) }.toList()
        cases += Case(if ("iphone" in f.name) "handy" else "webcam", f, truth)
    }
    // DeepDarts style labels: four outer double wire points (5|20, 17|3, 8|11, 13|6), then dart tips.
    val dd = File(a[2])
    File(dd, "images/small_sample").listFiles()!!.filter { it.extension.lowercase() in setOf("png", "jpg") }.forEach { f ->
        val l = File(dd, "labels/small_sample/${f.nameWithoutExtension}.txt").readLines().map { it.trim().split(" ") }.filter { it.size == 5 }
        fun p(r: List<String>) = Pt(r[1].toDouble(), r[2].toDouble())
        val deg = doubleArrayOf(-9.0, 171.0, 261.0, 81.0)
        val c = l.filter { it[0].toInt() < 4 }
        val h = Fit.homography(c.map(::p), c.map { Board.polar(170.0, deg[it[0].toInt()]) })
        if (h != null) cases += Case("fremd", f, l.filter { it[0] == "4" }.map { Board.score(h.map(p(it))) })
    }
    val vision = Vision(loadNets(a[1])); val crops = listOf<Double?>(null, 1.5, 1.15)
    val pool = Executors.newFixedThreadPool(4); val t0 = System.nanoTime()
    val res = pool.invokeAll(cases.map { c -> Callable {
        val im = loadImg(c.file); val cal = vision.calibrate(im)
        Triple(c, cal, crops.map { k -> cal?.let { vision.darts(im, it, 0.05f, k) } ?: emptyList() })
    } }).map { it.get() }
    pool.shutdown(); println("${cases.size} Fotos, ${(System.nanoTime() - t0) / 1_000_000_000} s")
    for ((g, r) in res.groupBy { it.first.group }) {
        println("== $g: ${r.size} Fotos, kalibriert ${r.count { it.second != null }}, Darts ${r.sumOf { it.first.truth.size }}")
        crops.forEachIndexed { ci, crop -> for (conf in listOf(0.05f, 0.1f, 0.15f, 0.2f, 0.3f)) {
            var found = 0; var right = 0; var extra = 0
            for ((c, _, t) in r) {
                val tips = t[ci].filter { it.conf >= conf }.toMutableList()
                for (h in c.truth) {
                    val b = tips.minByOrNull { it.board.dist(h.pos!!) }?.takeIf { it.board.dist(h.pos!!) < 20 } ?: continue
                    tips.remove(b); found++; if (Board.score(b.board).label == h.label) right++
                }
                extra += tips.size
            }
            println("ausschnitt=%-5s conf=%.2f gefunden=%d richtig=%d extra=%d".format(crop ?: "ganz", conf, found, right, extra))
        } }
    }
    res.filter { it.first.group == "fremd" }.forEach { (c, cal, t) ->
        println("${c.file.name}: soll=${c.truth.map { it.label }} ist=${t[1].filter { it.conf >= 0.15f }.map { Board.score(it.board).label }} cal=${cal?.points}") }
}
