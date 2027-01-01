package dartkamera

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

private class Memo(private val n: Net) : Net {
    private val seen = ConcurrentHashMap<Int, FloatArray>()
    override fun run(input: FloatArray, size: Int) = seen.getOrPut(input.contentHashCode()) { n.run(input, size) }
}

/** Replays the same turns with several detection variants; network results are shared between them. */
fun main(a: Array<String>) {
    val old = Tuning(false, 45, false); val new = Tuning()
    val variants = if (a.getOrNull(2) == "all") linkedMapOf("bisher" to old, "+bekannte" to Tuning(true, 45, false), "+schwach" to Tuning(true, 12, false), "+spiegel" to Tuning(true, 12, true))
        else if (a.getOrNull(2) == "hidden") linkedMapOf("sichtbar" to new.copy(hiddenMm = 0.0), "3 mm" to new.copy(hiddenMm = 3.0), "4 mm" to new, "6 mm" to new.copy(hiddenMm = 6.0))
        else if (a.getOrNull(2) == "zoom") linkedMapOf("ohne" to new) + listOf(1.3, 1.6, 2.0).flatMap { z -> listOf("$z" to new.copy(zoom = z), "$z mit" to new.copy(zoom = z, blend = true)) }
        else if (a.getOrNull(2) == "dark") listOf(0.0, 0.7, 1.0, 1.5, 2.0, 3.0).associate { "dunkel $it" to new.copy(darkMm = it) }
        else linkedMapOf("v0.2" to old.copy(compare = false), "v0.3" to new.copy(compare = false)) + if (File(a[1], "tip.onnx").exists()) linkedMapOf("ganz" to new.copy(near = false), "beide" to new, "eigenes" to new.copy(snapMm = 0.0)) else emptyMap()
    val raw = loadNets(a[1]); val pool = Executors.newFixedThreadPool(4); val t0 = System.nanoTime()
    val res = pool.invokeAll(File(a[0]).walk().filter { it.name.startsWith("throw-0-") && it.extension == "jpg" }.toList().map { f -> Callable {
        val vision = Vision(Nets(Memo(raw.crossings), Memo(raw.orientation), Memo(raw.darts), raw.tip?.let(::Memo), raw.dartsNear?.let(::Memo)))
        val cam = f.nameWithoutExtension.removePrefix("throw-0-"); val group = if ("iphone" in cam) "handy" else "webcam"
        val truth = Regex("segment: (\\d+)\\s+multiplier: (\\d+)").findAll(File(f.parentFile, "data.yaml").readText().substringAfter("dart_throws:"))
            .map { m -> Hit(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.toList()
        val ims = (0..truth.size).map { File(f.parentFile, "throw-$it-$cam.jpg") }.takeWhile { it.exists() }.map(::loadImg)
        variants.flatMap { (name, t) ->
            val eye = Eye(vision, true, t); eye.look(ims[0]); if (eye.calibration == null) return@flatMap emptyList(); eye.look(ims[0])
            if (a.getOrNull(2) == "double") return@flatMap if (ims.size < 3) emptyList() else {
                val got = ArrayList<NewDart>(); repeat(3) { (eye.look(ims[2]) as? Sight.Darts)?.let { got += it.darts } }
                val want = truth.take(2).map { it.label }.sorted(); val have = got.map { Board.score(it.board).label }.sorted()
                val kind = if (want == have) "richtig" else if (have.size < 2) "nur ${have.size}" else if (have.size > 2) "zu viele" else "FALSCH"
                listOf(listOf(name, group, kind, "${f.parent.substringAfter("throws/")} $cam soll=$want ist=$have", "1"))
            }
            (1 until ims.size).map { n ->
                val got = ArrayList<NewDart>(); repeat(3) { (eye.look(ims[n]) as? Sight.Darts)?.let { got += it.darts } }
                val want = truth[n - 1].label
                val kind = when { got.isEmpty() -> "nichts"; got.size > 1 -> "zu viele"
                    Board.score(got[0].board).label == want -> if (got[0].sure) "richtig" else "richtig?"
                    else -> if (got[0].sure) "FALSCH" else "falsch?" }
                listOf(name, group, kind, "${f.parent.substringAfter("throws/")} $n $cam soll=$want ist=${got.map { Board.score(it.board).label }}", got.firstOrNull()?.conf?.toString() ?: "0")
            }
        }
    } }).flatMap { it.get() }
    pool.shutdown(); println("${(System.nanoTime() - t0) / 1_000_000_000} s")
    for (v in variants.keys) for (g in listOf("handy", "webcam")) { val r = res.filter { it[0] == v && it[1] == g }
        println("%-17s %-6s %3d/%3d  %s".format(v, g, r.count { it[2].startsWith("richtig") }, r.size, r.groupingBy { it[2] }.eachCount().toSortedMap())) }
    for (v in listOf("beide", "eigenes")) for (t in listOf(0.4f, 0.5f, 0.6f, 0.7f, 0.8f)) { val r = res.filter { it[0] == v && it[2] != "nichts" && it[2] != "zu viele" }
        val low = r.filter { it[4].toFloat() < t }; val bad = r.filter { !it[2].startsWith("richtig") }
        if (r.isNotEmpty()) println("$v warnen unter $t: ${low.size} Warnungen, davon ${low.count { it in bad }} von ${bad.size} Fehlern") }
    if (a.getOrNull(2) in setOf("hidden", "dark")) res.groupBy { it[3].substringBefore(" ist=") }.values.filter { r -> r.map { it[3] }.toSet().size > 1 }.forEach { r -> println("anders: " + r.joinToString { it[0] + " " + it[3].substringAfter("throws/") }) }
    res.filter { it[0] == variants.keys.last() && !it[2].startsWith("richtig") }.sortedBy { it[2] }.take(40).forEach { println("${it[2]}: ${it[3]}") }
}
