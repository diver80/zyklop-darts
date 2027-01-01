package dartkamera

import java.io.File

/** Prints what the networks see in single pictures. Arguments: models, then pictures. */
fun main(a: Array<String>) {
    val v = Vision(loadNets(a[0]))
    for (p in a.drop(1)) {
        val im = loadImg(File(p)); val cal = v.calibrate(im) ?: run { println("$p no board"); null } ?: continue
        println("$p ${im.w}x${im.h} ${cal.handles}")
        for (d in v.darts(im, cal, 0.03f, null)) println("  ${Board.score(d.board).label} %.2f image=%.0f,%.0f board=%.0f,%.0f".format(d.conf, d.image.x, d.image.y, d.board.x, d.board.y))
    }
}
