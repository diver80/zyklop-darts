package dartkamera

import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** In-memory ring buffer for diagnostics, log downloads, and pre-filled GitHub issue reports. */
object AppLog {
    private const val MAX_LINES = 500
    private val lines = ArrayDeque<String>(MAX_LINES)
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
    @Volatile var deviceInfo: String = ""

    @Synchronized fun log(tag: String, msg: String) {
        val ts = fmt.format(Instant.now())
        val clean = msg.replace('\r', ' ').replace('\n', ' ').take(400)
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast("$ts [$tag] $clean")
    }

    @Synchronized fun error(tag: String, msg: String, e: Throwable? = null) {
        val detail = e?.let { ": ${it.javaClass.simpleName}: ${it.message}" } ?: ""
        log("$tag/ERR", "$msg$detail")
    }

    @Synchronized fun dump(extraHeader: String = "", tail: Int = MAX_LINES): String = buildString {
        appendLine("Zyklop Darts Diagnostic Log")
        appendLine("Time: ${Instant.now()}")
        if (deviceInfo.isNotBlank()) appendLine("Device: $deviceInfo")
        if (extraHeader.isNotBlank()) appendLine(extraHeader)
        appendLine("---")
        lines.takeLast(tail).forEach { appendLine(it) }
    }

    /** Issues are public: addresses in the home network and the access code stay out of them. */
    fun anonymous(s: String) = s.replace(Regex("\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/\\d{6})?"), "<address>").replace(Regex("/\\d{6}(?=\\D|$)"), "/<code>")

    fun githubIssueUrl(repo: String = "diver80/zyklop-darts", title: String = "", extra: String = ""): String {
        val recent = anonymous(dump(extra, tail = 35)).take(2600)
        val body = buildString {
            appendLine("### Was ist passiert?")
            appendLine("<!-- Bitte kurz beschreiben -->")
            appendLine()
            appendLine("### Schritte zum Nachstellen")
            appendLine("1. ")
            appendLine("2. ")
            appendLine()
            appendLine("### Diagnose-Log (Auszug)")
            appendLine("```")
            appendLine(recent.trimEnd())
            appendLine("```")
            appendLine("*(Vollständiges Log kann über „Log herunterladen“ als `zyklop-darts-log.txt` angehängt werden.)*")
        }
        val t = URLEncoder.encode(title.ifBlank { "Bug: " }, "UTF-8")
        val b = URLEncoder.encode(body, "UTF-8")
        return "https://github.com/$repo/issues/new?title=$t&body=$b"
    }
}
