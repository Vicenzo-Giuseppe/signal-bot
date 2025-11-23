package signalbot.bot

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val homeDir = System.getProperty("user.home")
private val logDir = File("$homeDir/.local/share/koog-bot/logs")
private val logFile by lazy {
    logDir.mkdirs()
    File(logDir, "koog.log")
}

fun getTimestamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))

fun formatCompactLogData(data: Map<String, Any>?): String {
    if (data == null) return ""

    val varColors = listOf(MAUVE, PEACH, YELLOW, TEAL, RED, TEXT)
    val valColors = listOf(SKY, PINK, GREEN, LAVENDER, FLAMINGO, MAUVE)

    return data.entries.joinToString(" ", "• ", "") { (k, v) ->
        val varIndex = Math.abs(k.hashCode()) % varColors.size
        val valIndex = Math.abs(v.hashCode()) % valColors.size
        val varColor = varColors[varIndex]
        val valColor = valColors[valIndex]
        val displayValue = if (v is String) "\"$v\"" else v.toString()
        "${varColor}$k${RESET}=${valColor}$displayValue${RESET}"
    }
}

fun log(level: String, message: String, data: Map<String, String>? = null) {
    val formattedData = formatCompactLogData(data)
    val (icon, iconColor, msgColor) = when (level) {
        "INFO" -> Triple("◆", MAUVE, SUBTEXT0)
        "WARN" -> Triple("▲", YELLOW, PEACH)
        "ERROR" -> Triple("", RED, SAPPHIRE)
        "DEBUG" -> Triple("", BLUE, LAVENDER)
        "SUCCESS" -> Triple("✓", TEAL, GREEN)
        else -> Triple("▪", SUBTEXT0, BLUE)
    }

    val logEntry = "${BG_BASE}${FLAMINGO}[${getTimestamp()}]${RESET} ${iconColor}${icon}${RESET} ${msgColor}$message${RESET} $formattedData"

    println(logEntry)

    // Save to log file
    try {
        logFile.appendText("[${getTimestamp()}] $level: $message $formattedData\n")
    } catch (e: Exception) {
        // Silently fail
    }
}
