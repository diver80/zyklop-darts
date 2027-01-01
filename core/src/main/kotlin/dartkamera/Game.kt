package dartkamera

class Turn(val player: Int) { val darts = ArrayList<Hit>() }

class Leg(val starter: Int) { val turns = arrayListOf(Turn(starter)) }

/** "Anna" for anna.berg@example.com or anna80@example.com. */
fun firstName(account: String): String {
    val n = account.substringBefore('@').split('.', '_', '-', '+', ' ').firstOrNull { p -> p.any { it.isLetter() } } ?: return ""
    return n.trimEnd { it.isDigit() }.replaceFirstChar { it.uppercase() }.take(20)
}

enum class GameMode(val id: String, val de: String, val en: String) {
    X01("x01", "X01", "X01"),
    CLOCK("clock", "Around the Clock", "Around the Clock"),
    CRICKET("cricket", "Cricket", "Cricket");
    companion object { fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: X01 }
}

data class LegStat(
    val player: Int,
    val darts: Int,
    val points: Int,
    val first9Darts: Int,
    val first9Points: Int,
    val highestVisit: Int,
    val tons100: Int,
    val tons140: Int,
    val tons180: Int,
    val checkout: Int,
    val wonLeg: Boolean
)

/** X01, Around the Clock and Cricket with legs and sets. All state is derived from legs and turns, so any dart can be corrected or undone. */
class Game(
    names: List<String>,
    val start: Int,
    val doubleOut: Boolean,
    val legsToWin: Int = 1,
    val setsToWin: Int = 1,
    first: Int = 0,
    val profileIds: List<String?> = List(names.size) { null },
    val matchId: String = StatsStore.newId(),
    val mode: GameMode = GameMode.X01
) {
    private val _names = names.toMutableList()
    val names: List<String> get() = _names
    val legs = arrayListOf(Leg(first))
    val leg get() = legs.last()
    val turns get() = leg.turns
    val turn get() = turns.last()
    val player get() = turn.player

    private class Progress(val sets: IntArray, val legs: IntArray, val completedSets: List<IntArray>, val setNumber: Int, val legNumber: Int, val setStarter: Int, val legWinner: Int?, val setWinner: Int?, val matchWinner: Int?)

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

    private class CricketState(val marks: Array<IntArray>, val points: IntArray, val winner: Int?)

    private fun restIn(l: Leg, p: Int) = l.turns.filter { it.player == p }.fold(start) { r, t -> after(r, t).first }

    private fun clockIndexIn(l: Leg, p: Int): Int {
        var idx = 0
        for (t in l.turns) {
            if (t.player != p) continue
            for (d in t.darts) if (idx < CLOCK_TARGETS.size && d.segment == CLOCK_TARGETS[idx]) idx++
        }
        return idx
    }

    private fun cricketIn(l: Leg): CricketState {
        val marks = Array(names.size) { IntArray(CRICKET_NUMS.size) }
        val points = IntArray(names.size)
        var win: Int? = null
        outer@ for (t in l.turns) {
            val p = t.player
            for (d in t.darts) {
                val ti = CRICKET_NUMS.indexOf(d.segment)
                if (ti >= 0 && d.mult > 0) {
                    val cur = marks[p][ti]
                    val used = minOf(d.mult, (3 - cur).coerceAtLeast(0))
                    val extra = d.mult - used
                    marks[p][ti] = cur + used
                    if (extra > 0 && names.size > 1 && names.indices.any { it != p && marks[it][ti] < 3 }) {
                        points[p] += d.segment * extra
                    }
                }
                if (marks[p].all { it >= 3 } && (names.size == 1 || names.indices.all { it == p || points[p] >= points[it] })) {
                    win = p; break@outer
                }
            }
        }
        return CricketState(marks, points, win)
    }

    private fun legWinnerOf(l: Leg): Int? = when (mode) {
        GameMode.X01 -> names.indices.firstOrNull { restIn(l, it) == 0 }
        GameMode.CLOCK -> names.indices.firstOrNull { clockIndexIn(l, it) >= CLOCK_TARGETS.size }
        GameMode.CRICKET -> cricketIn(l).winner
    }

    private fun progress(): Progress {
        val sets = IntArray(names.size)
        val curLegs = IntArray(names.size)
        val doneSets = ArrayList<IntArray>()
        var setNo = 1
        var legNo = 1
        var setStarter = legs.first().starter
        var curLegWin: Int? = null
        var curSetWin: Int? = null
        var matchWin: Int? = null
        for ((idx, l) in legs.withIndex()) {
            val last = idx == legs.lastIndex
            val w = legWinnerOf(l)
            if (w != null) {
                curLegs[w]++
                if (last) curLegWin = w
                if (curLegs[w] >= legsToWin) {
                    sets[w]++
                    doneSets += curLegs.copyOf()
                    if (last) curSetWin = w
                    if (sets[w] >= setsToWin) matchWin = w
                    else if (!last) {
                        curLegs.fill(0)
                        setNo++
                        legNo = 1
                        setStarter = (setStarter + 1) % names.size
                    }
                } else if (!last) legNo++
            }
        }
        return Progress(sets, curLegs, doneSets, setNo, legNo, setStarter, curLegWin, curSetWin, matchWin)
    }

    fun rest(p: Int) = restIn(leg, p)
    fun clockProgress(p: Int) = clockIndexIn(leg, p)
    fun clockTarget(p: Int) = CLOCK_TARGETS.getOrNull(clockIndexIn(leg, p)) ?: 0
    fun clockTargetLabel(p: Int) = when (val t = clockTarget(p)) { 0 -> "✓"; 25 -> "BULL"; else -> "$t" }
    fun cricketMarks(p: Int): IntArray = cricketIn(leg).marks[p]
    fun cricketPoints(p: Int): Int = cricketIn(leg).points[p]
    fun cricketClosedByAll(targetIndex: Int): Boolean = cricketIn(leg).let { st -> names.indices.all { st.marks[it][targetIndex] >= 3 } }
    fun setsWon(p: Int) = progress().sets[p]
    fun legsWon(p: Int) = progress().legs[p]
    val completedSets: List<List<Int>> get() = progress().completedSets.map { it.toList() }
    val setNumber get() = progress().setNumber
    val legNumber get() = progress().legNumber
    val legWinner get() = progress().legWinner
    val setWinner get() = progress().setWinner
    val winner get() = progress().matchWinner
    val isBust get() = mode == GameMode.X01 && after(restBefore(turn), turn).second
    val turnScore get() = if (mode != GameMode.X01) turn.darts.sumOf { it.score } else if (isBust) 0 else turn.darts.sumOf { it.score }
    val turnDone get() = legWinner != null || isBust || turn.darts.size >= 3

    fun average(p: Int): Double {
        var scored = 0
        var darts = 0
        for (l in legs) {
            val w = legWinnerOf(l)
            val ts = l.turns.filter { it.player == p && (l !== leg || it !== turn || it.darts.isNotEmpty()) }
            if (ts.isEmpty()) continue
            scored += start - restIn(l, p)
            val winTurn = if (w == p) l.turns.lastOrNull { it.player == p } else null
            darts += ts.sumOf { if (l === leg && it === turn) it.darts.size else if (it === winTurn) it.darts.size else 3 }
        }
        return if (darts == 0) 0.0 else scored * 3.0 / darts
    }

    fun rename(newNames: List<String>) {
        for (i in _names.indices) newNames.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }?.let { _names[i] = it }
    }

    /** Takes over new names of guests. Players who were swapped, added or removed in the setup only count from the next game on. */
    fun renameGuests(old: List<PlayerSlot>, new: List<PlayerSlot>) {
        if (old.size != new.size || old.groupingBy { it }.eachCount() == new.groupingBy { it }.eachCount()) return
        for (i in old.indices) {
            val a = old[i]; val b = new[i]; if (a == b || !a.isGuest || !b.isGuest || b.name.isBlank()) continue
            val k = (listOf(i) + _names.indices).firstOrNull { profileIds.getOrNull(it) == null && _names.getOrNull(it) == a.name.trim() } ?: continue
            _names[k] = b.name.trim()
        }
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
        when (mode) {
            GameMode.X01 -> {
                for (n in 1 until turn.darts.size) {
                    var r = restBefore(turn); var end = false
                    for (d in turn.darts.take(n)) { r -= d.score; end = bust(r, d) || r == 0; if (end) break }
                    if (end) { while (turn.darts.size > n) turn.darts.removeAt(turn.darts.size - 1); return }
                }
            }
            GameMode.CLOCK, GameMode.CRICKET -> {
                val orig = turn.darts.toList()
                for (n in 1 until orig.size) {
                    turn.darts.clear(); turn.darts.addAll(orig.take(n))
                    if (legWinnerOf(leg) != null) return
                }
                turn.darts.clear(); turn.darts.addAll(orig)
            }
        }
    }

    fun next() {
        val p = progress()
        if (p.matchWinner != null) return
        if (p.legWinner != null) {
            val starter = if (p.setWinner != null) (p.setStarter + 1) % names.size else (leg.starter + 1) % names.size
            legs += Leg(starter)
        } else {
            turns += Turn((player + 1) % names.size)
        }
    }

    fun undo() {
        if (turn.darts.isNotEmpty()) turn.darts.removeAt(turn.darts.size - 1)
        else if (turns.size > 1) turns.removeAt(turns.size - 1)
        else if (legs.size > 1) legs.removeAt(legs.size - 1)
    }

    /** Names one turn of one game, so that a correction cannot land on the next player. */
    val turnId get() = "$matchId.${legs.size}.${turns.size}"
    private val previousId get() = when { turn.darts.isNotEmpty() -> null; turns.size > 1 -> "$matchId.${legs.size}.${turns.size - 1}"; legs.size > 1 -> "$matchId.${legs.size - 1}.${legs[legs.size - 2].turns.size}"; else -> null }

    /** Runs [change] on the turn [id]; also when the next player is already up but has not thrown yet. False when it is too late. */
    fun correct(id: String, change: () -> Unit): Boolean {
        if (id == turnId) { change(); return true }
        if (id != previousId) return false
        undo(); val won = legWinner; change()
        if (winner == null && legWinner == won) next()
        return true
    }

    /** Returns completed-leg statistics per player, or null if leg [legIndex] is not finished yet. */
    fun legStats(legIndex: Int): List<LegStat>? {
        val l = legs.getOrNull(legIndex) ?: return null
        val w = legWinnerOf(l) ?: return null
        return names.indices.map { p ->
            var r = start
            var darts = 0
            var points = 0
            var f9Darts = 0
            var f9Points = 0
            var visits = 0
            var hi = 0
            var t100 = 0
            var t140 = 0
            var t180 = 0
            var checkout = 0
            for (t in l.turns) {
                if (t.player != p) continue
                if (l === leg && t === turn && t.darts.isEmpty()) continue
                val (afterRest, busted) = after(r, t)
                val scored = if (busted) 0 else r - afterRest
                val winTurn = w == p && afterRest == 0 && !busted
                val d = if (winTurn) t.darts.size else 3
                darts += d
                points += scored
                if (visits < 3) { f9Darts += d; f9Points += scored }
                visits++
                if (scored > hi) hi = scored
                if (scored >= 100) t100++
                if (scored >= 140) t140++
                if (scored == 180) t180++
                if (winTurn) checkout = r
                r = afterRest
                if (winTurn) break
            }
            LegStat(p, darts, points, f9Darts, f9Points, hi, t100, t140, t180, checkout, w == p)
        }
    }

    /** The whole game as text, so that it survives a restart of the app. */
    fun save(): String {
        val head = if (mode == GameMode.X01 && legsToWin == 1 && setsToWin == 1 && profileIds.all { it == null }) "$start"
        else "$start,$legsToWin,$setsToWin,$matchId,${mode.id}"
        val body = legs.joinToString(";") { l ->
            "${l.starter}@" + l.turns.joinToString("/") { t -> "${t.player}:" + t.darts.joinToString(",") { "${it.mult}x${it.segment}" } }
        }
        val playerLines = names.indices.map { i -> profileIds.getOrNull(i)?.let { "$it\t${names[i]}" } ?: names[i] }
        return listOf(head, if (doubleOut) "1" else "0", body).plus(playerLines).joinToString("\n")
    }

    val checkout: List<Hit>? get() = if (mode != GameMode.X01 || turnDone) null else finish(rest(player), 3 - turn.darts.size, doubleOut)

    companion object {
        val CLOCK_TARGETS = (1..20).toList() + 25
        val CRICKET_NUMS = listOf(20, 19, 18, 17, 16, 15, 25)

        fun load(text: String): Game? = try {
            val l = text.split("\n"); val rawPlayers = l.drop(3); require(rawPlayers.isNotEmpty())
            val pids = rawPlayers.map { if ('\t' in it) it.substringBefore('\t').ifBlank { null } else null }
            val names = rawPlayers.map { if ('\t' in it) it.substringAfter('\t') else it }
            val head = l[0].split(",")
            val start = head[0].toInt()
            val legsToWin = head.getOrNull(1)?.toInt()?.also { require(it in 1..15) } ?: 1
            val setsToWin = head.getOrNull(2)?.toInt()?.also { require(it in 1..15) } ?: 1
            val matchId = head.getOrNull(3)?.takeIf { it.isNotBlank() } ?: StatsStore.newId()
            val mode = GameMode.fromId(head.getOrNull(4))
            val parsedLegs = l[2].split(";").map { legText ->
                val hasStarter = '@' in legText
                val starter = if (hasStarter) legText.substringBefore('@').toInt().also { require(it in names.indices) } else 0
                val turnsText = if (hasStarter) legText.substringAfter('@') else legText
                val ts = turnsText.split("/").map { t ->
                    Turn(t.substringBefore(':').toInt().also { require(it in names.indices) }).apply {
                        t.substringAfter(':').split(",").filter { it.isNotEmpty() }.forEach { d -> darts += Hit(d.substringAfter('x').toInt(), d.substringBefore('x').toInt()) }
                    }
                }
                Leg(starter).apply { turns.clear(); turns += ts }
            }
            Game(names, start, l[1] == "1", legsToWin, setsToWin, parsedLegs.first().starter, pids, matchId, mode).also { it.legs.clear(); it.legs += parsedLegs }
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
