package dartkamera

import ai.onnxruntime.*
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.imageio.ImageIO

class OrtNet(path: String, threads: Int) : Net {
    private val env = OrtEnvironment.getEnvironment()
    private val s = env.createSession(path, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    override fun run(input: FloatArray, size: Int): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, (input.size / size / size).toLong(), size.toLong(), size.toLong())).use { t ->
            s.run(mapOf(s.inputNames.first() to t)).use { r ->
                val b = (r[0] as OnnxTensor).floatBuffer; FloatArray(b.remaining()).also { b.get(it) }
            }
        }
}

fun loadNets(dir: String, threads: Int = 3) =
    if (File(dir, "tip.onnx").exists()) Nets(OrtNet("$dir/crossings.onnx", threads), OrtNet("$dir/orientation.onnx", threads), OrtNet("$dir/darts.onnx", threads), OrtNet("$dir/tip.onnx", threads), File(dir, "darts640.onnx").takeIf { it.exists() }?.let { OrtNet(it.path, threads) }) else
    Nets(OrtNet("$dir/crossings.onnx", threads), OrtNet("$dir/orientation.onnx", threads), OrtNet("$dir/darts.onnx", threads))

fun loadImg(f: File): Img {
    val b = ImageIO.read(f); return Img(b.width, b.height, b.getRGB(0, 0, b.width, b.height, null, 0, b.width))
}

private class Row(val cam: String, val cal: Boolean, val wireMm: Double, val want: Int, val found: Int, val right: Int,
                  val extra: Int, val exact: Boolean, val tipMm: List<Double>, val note: String)

/** Compares calibration and scores with the labels of the dartscribe data set. */
fun main(a: Array<String>) {
    val vision = Vision(loadNets(a[1])); val crop = a[2].toDouble().takeIf { it > 0 }; val conf = a[3].toFloat()
    val jobs = File(a[0]).walk().filter { it.name.startsWith("throw-") && it.extension == "jpg" }.toList()
    val pool = Executors.newFixedThreadPool(4); val t0 = System.nanoTime()
    val rows = pool.invokeAll(jobs.map { f -> Callable {
        val yaml = File(f.parentFile, "data.yaml").readText()
        val n = f.name.split("-")[1].toInt(); val cam = f.nameWithoutExtension.substringAfter("$n-")
        val truth = Regex("segment: (\\d+)\\s+multiplier: (\\d+)\\s+score: \\d+\\s+board_position:\\s+x: (\\S+)\\s+y: (\\S+)")
            .findAll(yaml.substringAfter("dart_throws:")).take(n)
            .map { m -> val g = m.groupValues; Hit(g[1].toInt(), g[2].toInt(), Pt(g[3].toDouble() * 170, -g[4].toDouble() * 170)) }.toList()
        val im = loadImg(f); val cal = vision.calibrate(im)
        if (cal == null) return@Callable Row(cam, false, 0.0, n, 0, 0, 0, false, emptyList(), "${f.path}: keine Kalibrierung")
        val part = yaml.substringAfter("name: $cam").substringBefore("source:")
        val wire = Regex("ring_wire: DoubleOuter\\s+radial_wire: Between20And1\\s+position:\\s+x: (\\S+)\\s+y: (\\S+)").find(part)!!.groupValues
        val wireMm = cal.toBoard.map(wire[1].toDouble(), wire[2].toDouble()).dist(Board.polar(170.0, 9.0))
        val tips = vision.darts(im, cal, conf, crop).toMutableList(); val all = tips.size
        var right = 0; var found = 0; val mm = ArrayList<Double>(); val bad = ArrayList<String>()
        for (t in truth) {
            val b = tips.minByOrNull { it.board.dist(t.pos!!) }?.takeIf { it.board.dist(t.pos!!) < 20 }
            if (b == null) { bad += "${t.label} fehlt"; continue }
            tips.remove(b); found++; mm += b.board.dist(t.pos!!)
            val s = Board.score(b.board)
            if (s.label == t.label) right++ else bad += "${t.label} als ${s.label}"
        }
        Row(cam, true, wireMm, truth.size, found, right, all - found, right == truth.size && all == found, mm,
            "${f.path.substringAfter("throws/")}: $bad extra=${all - found} draht=%.1f n=${cal.points} e=%.2f".format(wireMm, cal.errorMm))
    } }).map { it.get() }
    pool.shutdown()
    println("${rows.size} Bilder in ${(System.nanoTime() - t0) / 1_000_000_000} s")
    for ((cam, r) in (rows.groupBy { it.cam } + ("alle" to rows))) {
        val mm = r.flatMap { it.tipMm }.sorted()
        println("%-9s n=%d kalibriert=%d ausgerichtet=%d | Darts=%d gefunden=%d richtig=%d extra=%d | Bild exakt=%d | Spitze median=%.1f p90=%.1f mm".format(
            cam, r.size, r.count { it.cal }, r.count { it.cal && it.wireMm < 8 }, r.sumOf { it.want }, r.sumOf { it.found }, r.sumOf { it.right },
            r.sumOf { it.extra }, r.count { it.exact }, mm.getOrElse(mm.size / 2) { 0.0 }, mm.getOrElse(mm.size * 9 / 10) { 0.0 }))
    }
    rows.filter { !it.exact }.take(25).forEach { println(it.note) }
}
