package dartkamera

/** Everything the browser page can show and change. */
data class Settings(val names: List<String>, val start: Int, val doubleOut: Boolean, val calls: Set<Call>, val english: Boolean, val uiEnglish: Boolean,
                    val voice: Boolean, val rate: Float, val light: Boolean, val hasLight: Boolean, val playing: Boolean) {
    fun json(): String {
        val who = names.joinToString(",") { Json.str(it) }
        val what = Call.entries.joinToString(",") { """{"id":"${it.id}","de":${Json.str(it.de)},"en":${Json.str(it.en)},"on":${it in calls}}""" }
        return """{"names":[$who],"start":$start,"doubleOut":$doubleOut,"calls":[$what],"english":$english,"uiEnglish":$uiEnglish,"voice":$voice,"rate":$rate,"light":$light,"hasLight":$hasLight,"playing":$playing}"""
    }

    /** These settings with one changed by the browser, or null when the request makes no sense. */
    fun with(key: String, value: String): Settings? {
        val on = when (value) { "1" -> true; "0" -> false; else -> null }
        Call.entries.firstOrNull { "call.${it.id}" == key }?.let { c -> return on?.let { copy(calls = if (it) calls + c else calls - c) } }
        return when (key) {
            "names" -> value.split("\n").map { n -> n.filter { it >= ' ' }.take(20) }.takeIf { it.size in 1..8 }?.let { copy(names = it) }
            "start" -> value.toIntOrNull()?.takeIf { it in STARTS }?.let { copy(start = it) }
            "rate" -> value.toFloatOrNull()?.takeIf { it in 0.5f..2f }?.let { copy(rate = it) }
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
