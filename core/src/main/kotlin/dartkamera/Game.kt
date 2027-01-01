package dartkamera

class Turn(val player: Int) { val darts = ArrayList<Hit>() }

/** "Anna" for anna.berg@example.com or anna80@example.com. */
fun firstName(account: String): String {
    val n = account.substringBefore('@').split('.', '_', '-', '+', ' ').firstOrNull { p -> p.any { it.isLetter() } } ?: return ""
    return n.trimEnd { it.isDigit() }.replaceFirstChar { it.uppercase() }.take(20)
}

/** X01. All state is derived from the list of turns, so any dart can be corrected or undone. */
class Game(val names: List<String>, val start: Int, val doubleOut: Boolean, first: Int = 0) {
    val turns = arrayListOf(Turn(first))
    val turn get() = turns.last()
    val player get() = turn.player

    private fun bust(rest: Int, last: Hit) = rest < 0 || (doubleOut && (rest == 1 || (rest == 0 && !last.isDouble)))

    private fun after(rest: Int, t: Turn): Pair<Int, Boolean> {
        var r = rest
        for (d in t.darts) { r -= d.score; if (bust(r, d)) return rest to true; if (r == 0) break }
        return r to false
    }

    private fun restBefore(t: Turn): Int {
        var r = start
        for (x in turns) { if (x === t) break; if (x.player == t.player) r = after(r, x).first }
        return r
    }

    fun rest(p: Int) = turns.filter { it.player == p }.fold(start) { r, t -> after(r, t).first }
    val isBust get() = after(restBefore(turn), turn).second
    val winner get() = names.indices.firstOrNull { rest(it) == 0 }
    val turnScore get() = if (isBust) 0 else turn.darts.sumOf { it.score }
    val turnDone get() = winner != null || isBust || turn.darts.size >= 3

    fun average(p: Int): Double {
        val t = turns.filter { it.player == p && (it !== turn || it.darts.isNotEmpty()) }
        val n = t.sumOf { if (it === turn) it.darts.size else if (winner == p) it.darts.size else 3 }
        return if (n == 0) 0.0 else (start - rest(p)) * 3.0 / n
    }

    fun add(h: Hit): Boolean { if (turnDone) return false; turn.darts += h; return true }

    fun replace(i: Int, h: Hit) {
        if (i in turn.darts.indices) turn.darts[i] = h
        else if (i < 3 && !turnDone) { while (turn.darts.size < i) turn.darts += Hit.MISS; turn.darts += h }
        trim()
    }

    fun remove(i: Int) { if (i in turn.darts.indices) turn.darts.removeAt(i) }

    /** Darts after a finish or a bust do not count. */
    private fun trim() {
        for (n in 1 until turn.darts.size) {
            var r = restBefore(turn); var end = false
            for (d in turn.darts.take(n)) { r -= d.score; end = bust(r, d) || r == 0; if (end) break }
            if (end) { while (turn.darts.size > n) turn.darts.removeAt(turn.darts.size - 1); return }
        }
    }

    fun next() { if (winner == null) turns += Turn((player + 1) % names.size) }

    fun undo() {
        if (turn.darts.isNotEmpty()) turn.darts.removeAt(turn.darts.size - 1)
        else if (turns.size > 1) turns.removeAt(turns.size - 1)
    }

    /** The whole game as text, so that it survives a restart of the app. */
    fun save() = listOf("$start", if (doubleOut) "1" else "0", turns.joinToString("/") { t -> "${t.player}:" + t.darts.joinToString(",") { "${it.mult}x${it.segment}" } }).plus(names).joinToString("\n")

    val checkout: List<Hit>? get() = if (turnDone) null else finish(rest(player), 3 - turn.darts.size, doubleOut)

    companion object {
        fun load(text: String): Game? = try {
            val l = text.split("\n"); val names = l.drop(3); val turns = l[2].split("/").map { t ->
                Turn(t.substringBefore(':').toInt().also { require(it in names.indices) }).apply { t.substringAfter(':').split(",").filter { it.isNotEmpty() }.forEach { d -> darts += Hit(d.substringAfter('x').toInt(), d.substringBefore('x').toInt()) } } }
            Game(names, l[0].toInt(), l[1] == "1").also { it.turns.clear(); it.turns += turns }
        } catch (_: Exception) { null }

        private val ALL = (20 downTo 1).map { Hit(it, 3) } + Hit(25, 2) + Hit(25, 1) + (20 downTo 1).map { Hit(it, 1) } + (20 downTo 1).map { Hit(it, 2) }
        private val LAST = listOf(20, 16, 18, 12, 10, 8, 4, 14, 6, 2, 19, 17, 15, 13, 11, 9, 7, 5, 3, 1).map { Hit(it, 2) } + Hit(25, 2)

        fun finish(rest: Int, darts: Int, doubleOut: Boolean): List<Hit>? {
            if (rest !in 1..180) return null
            val last = if (doubleOut) LAST else (20 downTo 1).map { Hit(it, 1) } + LAST + ALL
            for (n in 1..darts) {
                if (n == 1) { last.firstOrNull { it.score == rest }?.let { return listOf(it) }; continue }
                for (l in last) for (a in ALL) {
                    if (n == 2) { if (a.score + l.score == rest) return listOf(a, l) }
                    else for (b in ALL) if (a.score + b.score + l.score == rest) return listOf(a, b, l)
                }
            }
            return null
        }
    }
}
