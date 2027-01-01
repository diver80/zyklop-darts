package dartkamera

/** What is called. [id] is used for saving and by the browser page. */
enum class Call(val id: String, val de: String, val en: String, val usual: Boolean = true) {
    DART("dart", "Jeder Treffer", "Every dart"),
    SUM("sum", "Summe nach drei Darts", "Total after three darts"),
    REST("rest", "Rest nach drei Darts", "Remaining score after three darts", false),
    PLAYER("player", "Spielerwechsel", "Next player"),
    CHECKOUT("checkout", "Rest, wenn ein Checkout möglich ist", "Remaining score when a checkout is possible"),
    BUST("bust", "Überworfen", "Bust"),
    START("start", "Spielbeginn", "Start of the game"),
    WIN("win", "Spielgewinn", "Winner")
}

/** Puts the calls into words. An empty text means that nothing is said. */
class Caller(private val on: Set<Call>, private val english: Boolean) {
    private fun t(de: String, en: String) = if (english) en else de

    fun name(h: Hit) = when {
        h.score == 0 -> t("Daneben", "Miss")
        h.segment == 25 -> if (h.mult == 2) "Bull" else t("Single Bull", "Outer bull")
        else -> listOf("", "Double ", "Triple ")[h.mult - 1] + h.segment
    }

    fun start(names: List<String>) = if (Call.START !in on) "" else "Game on!" + if (names.size < 2) "" else t(" ${names[0]} ist dran", " ${names[0]} to throw")

    /** Dart [i] of the turn and, after the third one, the sum. */
    fun dart(g: Game, i: Int): String {
        g.winner?.let { if (Call.WIN in on) return t("Spiel gewonnen, ${g.names[it]}!", "Game shot, ${g.names[it]}!") }
        g.setWinner?.let { if (Call.WIN in on) return t("Set gewonnen, ${g.names[it]}!", "Game shot, and the set, ${g.names[it]}!") }
        g.legWinner?.let { if (Call.WIN in on) return t("Leg gewonnen, ${g.names[it]}!", "Game shot, and the leg, ${g.names[it]}!") }
        val parts = ArrayList<String>()
        if (Call.DART in on) g.turn.darts.getOrNull(i)?.let { parts += name(it) }
        if (g.mode != GameMode.X01) return parts.joinToString(", ")
        if (g.isBust) { if (Call.BUST in on) parts += t("Überworfen", "No score") }
        else if (g.winner == null && g.turn.darts.size == 3) {
            if (Call.SUM in on) parts += if (g.turnScore == 180) t("Hundertachtzig!", "One hundred and eighty!") else if (Call.DART in on) t("zusammen ", "total ") + g.turnScore else "${g.turnScore}"
            if (Call.REST in on) parts += t("Rest ", "remaining ") + g.rest(g.player)
        }
        return parts.joinToString(", ") // no full stops: German voices read "5." as "fifth"
    }

    /** The player whose turn begins. */
    fun turn(g: Game): String {
        val n = g.names[g.player]; val who = Call.PLAYER in on && g.names.size > 1
        if (g.mode == GameMode.CLOCK) {
            val target = g.clockTargetLabel(g.player)
            return if (who) t("$n ist dran, Ziel $target", "$n to throw, target $target") else ""
        }
        if (g.mode == GameMode.CRICKET) return if (who) t("$n ist dran", "$n to throw") else ""
        val r = g.rest(g.player)
        return if (g.checkout != null && Call.CHECKOUT in on) (if (Call.PLAYER in on) "$n, " else "") + t("$r Rest", "you require $r")
        else if (who) t("$n ist dran", "$n to throw") else ""
    }
}
