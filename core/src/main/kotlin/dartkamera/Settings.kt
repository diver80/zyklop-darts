package dartkamera

/** Everything the browser page can show and change. */
data class Settings(
    val names: List<String>,
    val start: Int,
    val doubleOut: Boolean,
    val calls: Set<Call>,
    val english: Boolean,
    val uiEnglish: Boolean,
    val voice: Boolean,
    val rate: Float,
    val light: Boolean,
    val hasLight: Boolean,
    val playing: Boolean,
    val legsToWin: Int = 1,
    val setsToWin: Int = 1,
    val slots: List<PlayerSlot> = names.map { PlayerSlot(null, it) },
    val profiles: List<Profile> = emptyList(),
    val zoom: Float = 1f,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val hasSaved: Boolean = false,
    val savedSummary: String = "",
    val mode: GameMode = GameMode.X01,
    val version: String = ""
) {
    fun json(): String {
        val who = names.joinToString(",") { Json.str(it) }
        val sl = slots.joinToString(",") { """{"profileId":${it.profileId?.let(Json::str) ?: "null"},"name":${Json.str(it.name)}}""" }
        val pr = profiles.joinToString(",") { """{"id":${Json.str(it.id)},"name":${Json.str(it.name)},"createdAt":${it.createdAt}}""" }
        val what = Call.entries.joinToString(",") { """{"id":"${it.id}","de":${Json.str(it.de)},"en":${Json.str(it.en)},"on":${it in calls}}""" }
        return """{"names":[$who],"slots":[$sl],"profiles":[$pr],"mode":${Json.str(mode.id)},"start":$start,"legs":$legsToWin,"sets":$setsToWin,"doubleOut":$doubleOut,"calls":[$what],"english":$english,"uiEnglish":$uiEnglish,"voice":$voice,"rate":$rate,"light":$light,"hasLight":$hasLight,"zoom":$zoom,"minZoom":$minZoom,"maxZoom":$maxZoom,"playing":$playing,"hasSaved":$hasSaved,"savedSummary":${Json.str(savedSummary)},"version":${Json.str(version)}}"""
    }

    /** These settings with one changed by the browser, or null when the request makes no sense. */
    fun with(key: String, value: String): Settings? {
        val on = when (value) { "1" -> true; "0" -> false; else -> null }
        Call.entries.firstOrNull { "call.${it.id}" == key }?.let { c -> return on?.let { copy(calls = if (it) calls + c else calls - c) } }
        return when (key) {
            "names" -> value.split("\n").map { n -> n.filter { it >= ' ' }.take(20) }.takeIf { it.size in 1..8 }?.let { ns ->
                val newSlots = ns.mapIndexed { i, n -> PlayerSlot(slots.getOrNull(i)?.profileId, n) }
                copy(names = ns, slots = newSlots)
            }
            "slots" -> value.split("\n").map { line ->
                val hasTab = '\t' in line
                val pid = if (hasTab) line.substringBefore('\t').trim().ifEmpty { null } else null
                val rawName = (if (hasTab) line.substringAfter('\t') else line).filter { it >= ' ' }.take(20)
                val resolved = pid?.let { id -> profiles.firstOrNull { it.id == id }?.name } ?: rawName
                PlayerSlot(if (pid != null && profiles.any { it.id == pid }) pid else null, resolved)
            }.takeIf { it.size in 1..8 }?.let { sl -> copy(slots = sl, names = sl.map { it.name }) }
            "gameType" -> when (value) {
                "301", "501", "701" -> copy(mode = GameMode.X01, start = value.toInt())
                "clock" -> copy(mode = GameMode.CLOCK)
                "cricket" -> copy(mode = GameMode.CRICKET)
                else -> null
            }
            "mode" -> GameMode.entries.firstOrNull { it.id == value }?.let { copy(mode = it) }
            "start" -> value.toIntOrNull()?.takeIf { it in STARTS }?.let { copy(start = it) }
            "legs" -> value.toIntOrNull()?.takeIf { it in 1..15 }?.let { copy(legsToWin = it) }
            "sets" -> value.toIntOrNull()?.takeIf { it in 1..15 }?.let { copy(setsToWin = it) }
            "rate" -> value.toFloatOrNull()?.takeIf { it in 0.5f..2f }?.let { copy(rate = it) }
            "zoom" -> value.toFloatOrNull()?.takeIf { it in 0.5f..10f }?.let { copy(zoom = it) }
            "doubleOut" -> on?.let { copy(doubleOut = it) }
            "english" -> on?.let { copy(english = it) }
            "uiEnglish" -> on?.let { copy(uiEnglish = it) }
            "voice" -> on?.let { copy(voice = it) }
            "light" -> on?.let { copy(light = it) }
            else -> null
        }
    }

    companion object { val STARTS = listOf(301, 501, 701) }
}
