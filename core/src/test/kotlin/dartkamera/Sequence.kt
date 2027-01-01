package dartkamera

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Replays whole labelled turns through [Eye] exactly as the app does: each picture twice, then the empty board again. */
fun main(a: Array<String>) {
    val vision = Vision(loadNets(a[1])); val pool = Executors.newFixedThreadPool(4); val t0 = System.nanoTime()
    val first = File(a[0]).walk().filter { it.name.startsWith("throw-0-") && it.extension == "jpg" }.toList()
    val res = pool.invokeAll((if (a.getOrNull(2) == "both") listOf(true, false) else listOf(true)).flatMap { net -> first.map { f -> Callable {
        val cam = f.nameWithoutExtension.removePrefix("throw-0-"); val eye = Eye(vision, net)
        val key = (if (net) "mit Netz" else "nur Bildvergleich") + " / " + (if ("iphone" in cam) "handy" else "webcam")
        val truth = Regex("segment: (\\d+)\\s+multiplier: (\\d+)").findAll(File(f.parentFile, "data.yaml").readText().substringAfter("dart_throws:"))
            .map { m -> Hit(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.toList()
        val out = ArrayList<Triple<String, String, String>>()
        val im0 = loadImg(f)
        if (eye.look(im0) != Sight.Calibrated) { out += Triple(key, "nicht kalibriert", f.path); return@Callable out }
        eye.look(im0)
        for (n in 1..truth.size) {
            val g = File(f.parentFile, "throw-$n-$cam.jpg"); if (!g.exists()) break
            val im = loadImg(g); val got = ArrayList<NewDart>(); repeat(3) { (eye.look(im) as? Sight.Darts)?.let { got += it.darts } }
            val kind = when {
                got.isEmpty() -> "nichts"
                got.size > 1 -> "zu viele"
                Board.score(got[0].board).label == truth[n - 1].label -> if (got[0].sure) "richtig" else "richtig, unsicher"
                else -> if (got[0].sure) "FALSCH" else "falsch, unsicher"
            }
            out += Triple(key, kind, "${g.path.substringAfter("throws/")} soll=${truth[n - 1].label} ist=${got.map { Board.score(it.board).label }}")
        }
        var cleared = false; repeat(3) { if (eye.look(im0) == Sight.Cleared) cleared = true }
        out += Triple(key, if (cleared) "leer erkannt" else "LEER VERPASST", f.path)
        out
    } } }).flatMap { it.get() }
    pool.shutdown(); println("${(System.nanoTime() - t0) / 1_000_000_000} s")
    res.groupBy { it.first }.toSortedMap().forEach { (k, v) -> println("$k: ${v.groupingBy { it.second }.eachCount().toSortedMap()}") }
    res.filter { it.first.startsWith("mit") && (it.second in setOf("FALSCH", "zu viele", "nichts", "LEER VERPASST")) }.sortedBy { it.third }.take(60).forEach { println("${it.second}: ${it.third}") }
}
