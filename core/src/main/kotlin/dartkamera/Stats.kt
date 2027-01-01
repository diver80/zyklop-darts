package dartkamera

import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.Locale

data class Profile(val id: String, val name: String, val createdAt: Long = System.currentTimeMillis())

data class PlayerSlot(val profileId: String?, val name: String) {
    val isGuest get() = profileId == null
}

data class LegRecord(
    val matchId: String,
    val legIndex: Int,
    val timestamp: Long,
    val profileId: String,
    val startScore: Int,
    val doubleOut: Boolean,
    val darts: Int,
    val points: Int,
    val first9Darts: Int,
    val first9Points: Int,
    val highestVisit: Int,
    val tons100: Int,
    val tons140: Int,
    val tons180: Int,
    val checkout: Int,
    val wonLeg: Boolean,
    val wonMatch: Boolean
) {
    val key get() = "$matchId#$legIndex#$profileId"
    val avg get() = if (darts > 0) points * 3.0 / darts else 0.0
    val first9Avg get() = if (first9Darts > 0) first9Points * 3.0 / first9Darts else 0.0
}

enum class StatsPeriod { GAME, WEEK, MONTH }

data class ChartPoint(val key: String, val label: String, val avg: Double, val first9: Double, val legs: Int, val wins: Int, val darts: Int, val points: Int)

data class PlayerSummary(
    val profileId: String,
    val name: String,
    val legs: Int,
    val wins: Int,
    val matches: Int,
    val matchWins: Int,
    val avg: Double,
    val first9: Double,
    val bestLegAvg: Double,
    val highestVisit: Int,
    val highestCheckout: Int,
    val tons100: Int,
    val tons140: Int,
    val tons180: Int,
    val series: List<ChartPoint>
)

data class ImportResult(val ok: Boolean, val profilesImported: Int, val recordsImported: Int, val settings: Map<String, Any?>? = null, val error: String? = null)

/** Stores persistent player profiles and completed-leg statistics, with JSON/CSV backup and chart aggregation. */
class StatsStore {
    val profiles = ArrayList<Profile>()
    val records = ArrayList<LegRecord>()

    fun profile(id: String): Profile? = profiles.firstOrNull { it.id == id }

    fun addProfile(name: String, id: String = newId(), createdAt: Long = System.currentTimeMillis()): Profile? {
        val clean = cleanName(name); if (clean.isEmpty()) return null
        if (profiles.any { it.id == id }) return null
        return Profile(id, clean, createdAt).also { profiles += it }
    }

    fun renameProfile(id: String, name: String): Boolean {
        val clean = cleanName(name); if (clean.isEmpty()) return false
        val idx = profiles.indexOfFirst { it.id == id }; if (idx < 0) return false
        profiles[idx] = profiles[idx].copy(name = clean)
        return true
    }

    fun deleteProfile(id: String, deleteStats: Boolean = false): Boolean {
        val removed = profiles.removeAll { it.id == id }
        if (removed && deleteStats) records.removeAll { it.profileId == id }
        return removed
    }

    /** Synchronizes completed X01 legs of [g] into [records]. Safe across undo and dart corrections. */
    fun syncGame(g: Game, now: Long = System.currentTimeMillis()): Boolean {
        if (g.mode != GameMode.X01) return false
        val existingTimes = records.filter { it.matchId == g.matchId }.associate { it.key to it.timestamp }
        val fresh = ArrayList<LegRecord>()
        val matchWinner = g.winner
        for (legIndex in g.legs.indices) {
            val legStats = g.legStats(legIndex) ?: continue
            for (s in legStats) {
                val pid = g.profileIds.getOrNull(s.player) ?: continue
                if (s.darts <= 0) continue
                val key = "${g.matchId}#$legIndex#$pid"
                if (profile(pid) == null && key !in existingTimes) continue // deleted together with the statistics
                val ts = existingTimes[key] ?: now
                fresh += LegRecord(
                    matchId = g.matchId,
                    legIndex = legIndex,
                    timestamp = ts,
                    profileId = pid,
                    startScore = g.start,
                    doubleOut = g.doubleOut,
                    darts = s.darts,
                    points = s.points,
                    first9Darts = s.first9Darts,
                    first9Points = s.first9Points,
                    highestVisit = s.highestVisit,
                    tons100 = s.tons100,
                    tons140 = s.tons140,
                    tons180 = s.tons180,
                    checkout = s.checkout,
                    wonLeg = s.wonLeg,
                    wonMatch = matchWinner == s.player && legIndex == g.legs.lastIndex
                )
            }
        }
        val old = records.filter { it.matchId == g.matchId }
        if (old == fresh) return false
        records.removeAll { it.matchId == g.matchId }
        records += fresh
        return true
    }

    fun summarize(profileId: String, period: StatsPeriod, startFilter: Int? = null, zone: ZoneId = ZoneId.systemDefault()): PlayerSummary {
        val name = profile(profileId)?.name ?: profileId
        val list = records.filter { it.profileId == profileId && (startFilter == null || it.startScore == startFilter) }.sortedWith(compareBy({ it.timestamp }, { it.legIndex }))
        if (list.isEmpty()) return PlayerSummary(profileId, name, 0, 0, 0, 0, 0.0, 0.0, 0.0, 0, 0, 0, 0, 0, emptyList())
        val totalDarts = list.sumOf { it.darts }
        val totalPoints = list.sumOf { it.points }
        val f9Darts = list.sumOf { it.first9Darts }
        val f9Points = list.sumOf { it.first9Points }
        val matches = list.groupBy { it.matchId }
        val matchWins = matches.values.count { ls -> ls.any { it.wonMatch } }
        val grouped = LinkedHashMap<String, MutableList<LegRecord>>()
        val labels = HashMap<String, String>()
        val years = list.map { Instant.ofEpochMilli(it.timestamp).atZone(zone).year }.toSet()
        val multiYear = years.size > 1
        for (r in list) {
            val d = Instant.ofEpochMilli(r.timestamp).atZone(zone).toLocalDate()
            val (k, lbl) = when (period) {
                StatsPeriod.GAME -> r.matchId to "%02d.%02d".format(Locale.ROOT, d.dayOfMonth, d.monthValue)
                StatsPeriod.WEEK -> {
                    val wy = d.get(IsoFields.WEEK_BASED_YEAR)
                    val wn = d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                    val key = "%04d-W%02d".format(Locale.ROOT, wy, wn)
                    val label = if (multiYear) "KW%02d/%02d".format(Locale.ROOT, wn, wy % 100) else "KW%02d".format(Locale.ROOT, wn)
                    key to label
                }
                StatsPeriod.MONTH -> {
                    val key = "%04d-%02d".format(Locale.ROOT, d.year, d.monthValue)
                    val label = "%02d/%02d".format(Locale.ROOT, d.monthValue, d.year % 100)
                    key to label
                }
            }
            grouped.getOrPut(k) { ArrayList() } += r
            labels.putIfAbsent(k, lbl)
        }
        val series = grouped.map { (k, ls) ->
            val d = ls.sumOf { it.darts }; val p = ls.sumOf { it.points }
            val fd = ls.sumOf { it.first9Darts }; val fp = ls.sumOf { it.first9Points }
            ChartPoint(k, labels[k] ?: k, if (d > 0) p * 3.0 / d else 0.0, if (fd > 0) fp * 3.0 / fd else 0.0, ls.size, ls.count { it.wonLeg }, d, p)
        }
        return PlayerSummary(
            profileId = profileId,
            name = name,
            legs = list.size,
            wins = list.count { it.wonLeg },
            matches = matches.size,
            matchWins = matchWins,
            avg = if (totalDarts > 0) totalPoints * 3.0 / totalDarts else 0.0,
            first9 = if (f9Darts > 0) f9Points * 3.0 / f9Darts else 0.0,
            bestLegAvg = list.filter { it.wonLeg }.maxOfOrNull { it.avg } ?: 0.0,
            highestVisit = list.maxOf { it.highestVisit },
            highestCheckout = list.maxOf { it.checkout },
            tons100 = list.sumOf { it.tons100 },
            tons140 = list.sumOf { it.tons140 },
            tons180 = list.sumOf { it.tons180 },
            series = series
        )
    }

    fun statsJson(): String {
        val ps = profiles.joinToString(",") { """{"id":${Json.str(it.id)},"name":${Json.str(it.name)},"createdAt":${it.createdAt}}""" }
        val rs = records.joinToString(",") { r ->
            """{"matchId":${Json.str(r.matchId)},"legIndex":${r.legIndex},"timestamp":${r.timestamp},"profileId":${Json.str(r.profileId)},"startScore":${r.startScore},"doubleOut":${r.doubleOut},"darts":${r.darts},"points":${r.points},"first9Darts":${r.first9Darts},"first9Points":${r.first9Points},"highestVisit":${r.highestVisit},"tons100":${r.tons100},"tons140":${r.tons140},"tons180":${r.tons180},"checkout":${r.checkout},"wonLeg":${r.wonLeg},"wonMatch":${r.wonMatch}}"""
        }
        return """{"schemaVersion":$SCHEMA_VERSION,"profiles":[$ps],"records":[$rs]}"""
    }

    fun backupJson(settingsJson: String? = null, now: Long = System.currentTimeMillis()): String {
        val ps = profiles.joinToString(",") { """{"id":${Json.str(it.id)},"name":${Json.str(it.name)},"createdAt":${it.createdAt}}""" }
        val rs = records.joinToString(",") { r ->
            """{"matchId":${Json.str(r.matchId)},"legIndex":${r.legIndex},"timestamp":${r.timestamp},"profileId":${Json.str(r.profileId)},"startScore":${r.startScore},"doubleOut":${r.doubleOut},"darts":${r.darts},"points":${r.points},"first9Darts":${r.first9Darts},"first9Points":${r.first9Points},"highestVisit":${r.highestVisit},"tons100":${r.tons100},"tons140":${r.tons140},"tons180":${r.tons180},"checkout":${r.checkout},"wonLeg":${r.wonLeg},"wonMatch":${r.wonMatch}}"""
        }
        val setPart = if (settingsJson != null) ""","settings":$settingsJson""" else ""
        return """{"schemaVersion":$SCHEMA_VERSION,"exportedAt":$now$setPart,"profiles":[$ps],"records":[$rs]}"""
    }

    fun toCsv(zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        appendLine("date,matchId,legIndex,profile,startScore,doubleOut,darts,points,avg,first9Avg,highestVisit,tons100,tons140,tons180,checkout,wonLeg,wonMatch")
        for (r in records.sortedWith(compareBy({ it.timestamp }, { it.legIndex }))) {
            val date = Instant.ofEpochMilli(r.timestamp).atZone(zone).toLocalDateTime().toString()
            val pname = profile(r.profileId)?.name ?: r.profileId
            append(csvCell(date)).append(',').append(csvCell(r.matchId)).append(',').append(r.legIndex).append(',')
                .append(csvCell(pname)).append(',').append(r.startScore).append(',').append(r.doubleOut).append(',')
                .append(r.darts).append(',').append(r.points).append(',')
                .append("%.2f".format(Locale.ROOT, r.avg)).append(',').append("%.2f".format(Locale.ROOT, r.first9Avg)).append(',')
                .append(r.highestVisit).append(',').append(r.tons100).append(',').append(r.tons140).append(',').append(r.tons180).append(',')
                .append(r.checkout).append(',').append(r.wonLeg).append(',').append(r.wonMatch).append('\n')
        }
    }

    /** Validates and imports a JSON backup (or store snapshot). */
    fun importJson(text: String, merge: Boolean): ImportResult {
        val root = try { SimpleJson.parse(text) as? Map<*, *> } catch (e: Exception) { return ImportResult(false, 0, 0, error = "Ungültiges JSON: ${e.message}") }
            ?: return ImportResult(false, 0, 0, error = "JSON-Objekt erwartet")
        val ver = (root["schemaVersion"] as? Number)?.toInt() ?: return ImportResult(false, 0, 0, error = "schemaVersion fehlt")
        if (ver !in 1..SCHEMA_VERSION) return ImportResult(false, 0, 0, error = "Nicht unterstützte schemaVersion: $ver")
        val rawProfiles = root["profiles"] as? List<*> ?: return ImportResult(false, 0, 0, error = "profiles fehlt")
        val rawRecords = root["records"] as? List<*> ?: return ImportResult(false, 0, 0, error = "records fehlt")
        val parsedProfiles = ArrayList<Profile>()
        val seenProfileIds = HashSet<String>()
        for (item in rawProfiles) {
            val m = item as? Map<*, *> ?: return ImportResult(false, 0, 0, error = "Ungültiges Profil")
            val id = (m["id"] as? String)?.trim().orEmpty()
            val name = cleanName((m["name"] as? String).orEmpty())
            val createdAt = (m["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            if (id.isEmpty() || name.isEmpty() || !seenProfileIds.add(id)) return ImportResult(false, 0, 0, error = "Ungültige Profildaten")
            parsedProfiles += Profile(id, name, createdAt)
        }
        val parsedRecords = ArrayList<LegRecord>()
        val seenKeys = HashSet<String>()
        for (item in rawRecords) {
            val m = item as? Map<*, *> ?: return ImportResult(false, 0, 0, error = "Ungültiger Statistik-Eintrag")
            val matchId = (m["matchId"] as? String)?.trim().orEmpty()
            val legIndex = (m["legIndex"] as? Number)?.toInt() ?: -1
            val ts = (m["timestamp"] as? Number)?.toLong() ?: 0L
            val pid = (m["profileId"] as? String)?.trim().orEmpty()
            val startScore = (m["startScore"] as? Number)?.toInt() ?: 0
            val doubleOut = m["doubleOut"] as? Boolean ?: true
            val darts = (m["darts"] as? Number)?.toInt() ?: 0
            val points = (m["points"] as? Number)?.toInt() ?: -1
            val f9d = (m["first9Darts"] as? Number)?.toInt() ?: 0
            val f9p = (m["first9Points"] as? Number)?.toInt() ?: 0
            val hi = (m["highestVisit"] as? Number)?.toInt() ?: 0
            val t100 = (m["tons100"] as? Number)?.toInt() ?: 0
            val t140 = (m["tons140"] as? Number)?.toInt() ?: 0
            val t180 = (m["tons180"] as? Number)?.toInt() ?: 0
            val co = (m["checkout"] as? Number)?.toInt() ?: 0
            val wonLeg = m["wonLeg"] as? Boolean ?: false
            val wonMatch = m["wonMatch"] as? Boolean ?: false
            if (matchId.isEmpty() || legIndex < 0 || pid.isEmpty() || startScore <= 0 || darts <= 0 || points < 0)
                return ImportResult(false, 0, 0, error = "Ungültige Werte in Statistik-Eintrag")
            val rec = LegRecord(matchId, legIndex, ts, pid, startScore, doubleOut, darts, points, f9d, f9p, hi, t100, t140, t180, co, wonLeg, wonMatch)
            if (seenKeys.add(rec.key)) parsedRecords += rec
        }
        var addedP = 0
        var addedR = 0
        if (!merge) {
            profiles.clear(); profiles += parsedProfiles; addedP = parsedProfiles.size
            records.clear(); records += parsedRecords; addedR = parsedRecords.size
        } else {
            val haveP = profiles.mapTo(HashSet()) { it.id }
            for (p in parsedProfiles) if (haveP.add(p.id)) { profiles += p; addedP++ }
            val haveR = records.mapTo(HashSet()) { it.key }
            for (r in parsedRecords) if (haveR.add(r.key)) { records += r; addedR++ }
        }
        @Suppress("UNCHECKED_CAST")
        val settingsMap = root["settings"] as? Map<String, Any?>
        return ImportResult(true, addedP, addedR, settings = settingsMap)
    }

    companion object {
        const val SCHEMA_VERSION = 1
        private val rng = SecureRandom()
        fun newId(): String = "%08x".format(Locale.ROOT, rng.nextInt())
        fun cleanName(s: String): String = s.filter { it >= ' ' }.trim().take(20)
        /** Quotes a cell; a leading apostrophe keeps spreadsheets from running a name as a formula. */
        private fun csvCell(t: String) = csvQuoted(if (t.firstOrNull()?.let { it in "=+-@" } == true) "'$t" else t)
        private fun csvQuoted(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) '"' + s.replace("\"", "\"\"") + '"' else s
    }
}

/** Minimal strict JSON parser for local persistence and backup imports (no external dependency). */
object SimpleJson {
    fun parse(src: String): Any? {
        val p = Parser(src)
        val v = p.value()
        p.ws()
        if (p.i != src.length) error("Unerwartete Zeichen bei Position ${p.i}")
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        private var depth = 0
        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun value(): Any? {
            ws(); if (i >= s.length) error("Unerwartetes Ende")
            if (depth > 50) error("Zu tief verschachtelt")
            return when (s[i]) {
                '{' -> { depth++; obj().also { depth-- } }
                '[' -> { depth++; arr().also { depth-- } }
                '"' -> str()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                '-', in '0'..'9' -> num()
                else -> error("Unerwartetes Zeichen '${s[i]}' bei $i")
            }
        }
        private fun expect(lit: String) { if (!s.startsWith(lit, i)) error("'$lit' erwartet bei $i"); i += lit.length }
        private fun obj(): Map<String, Any?> {
            i++; val m = LinkedHashMap<String, Any?>(); ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws(); if (i >= s.length || s[i] != '"') error("Schlüssel erwartet bei $i")
                val k = str(); ws(); if (i >= s.length || s[i] != ':') error("':' erwartet bei $i"); i++
                m[k] = value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; return m }
                error("',' oder '}' erwartet bei $i")
            }
        }
        private fun arr(): List<Any?> {
            i++; val l = ArrayList<Any?>(); ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                l += value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; return l }
                error("',' oder ']' erwartet bei $i")
            }
        }
        private fun str(): String {
            i++; val b = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                if (c == '"') return b.toString()
                if (c == '\\') {
                    if (i >= s.length) error("Unvollständige Escape-Sequenz")
                    when (val e = s[i++]) {
                        '"', '\\', '/' -> b.append(e)
                        'b' -> b.append('\b'); 'f' -> b.append('\u000C'); 'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t')
                        'u' -> { if (i + 4 > s.length) error("Ungültiges \\u"); b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> error("Ungültige Escape-Sequenz \\$e")
                    }
                } else b.append(c)
            }
            error("Nicht geschlossener String")
        }
        private fun num(): Number {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && s[i] in '0'..'9') i++
            var dbl = false
            if (i < s.length && s[i] == '.') { dbl = true; i++; while (i < s.length && s[i] in '0'..'9') i++ }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) { dbl = true; i++; if (i < s.length && (s[i] == '+' || s[i] == '-')) i++; while (i < s.length && s[i] in '0'..'9') i++ }
            val tok = s.substring(start, i)
            return if (dbl) tok.toDouble() else tok.toLong()
        }
    }
}
