package signalbot.bot.messageprocessor

import signalbot.bot.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Centralized visual logging for the TUI/Console
 * Standardizes how envelopes, events, and messages are displayed
 */
object VisualLogger {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    enum class Direction(val icon: String, val text: String, val color: String) {
        INCOMING("📥", "ENTRADA", GREEN),
        OUTGOING("📤", "SAÍDA", BLUE)
    }

    enum class EventType(val icon: String, val color: String) {
        MESSAGE("💬", TEAL),
        COMMAND("󰬌", PEACH),
        REACTION("✨", PINK),
        REACTION_REMOVE("❌", RED),
        RECEIPT("✓", TEAL),
        RECEIPT_READ("👁", RED),
        TYPING("💬", MAUVE),
        DELETE("🗑️", RED),
        SYNC("🔄", BLUE)
    }

    /**
     * Main entry point for logging a standard envelope
     */
    fun logEnvelope(
        envelopeNum: Long,
        direction: Direction,
        account: String,
        senderName: String,
        senderId: String,
        receiverName: String,
        receiverId: String,
        timestamp: Long,
        content: String,
        eventType: EventType = EventType.MESSAGE,
        refInfo: String = ""
    ) {
        val time = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val uuid = senderId.takeLast(8) // Simulating the UUID logic from old repo

        // Icons mapping based on EventType
        val (icon, color) = when (eventType) {
            EventType.COMMAND -> "󰬌" to PEACH
            EventType.SYNC -> "󱍸" to BLUE
            EventType.DELETE -> "󰆴" to RED
            EventType.TYPING -> "󰩀" to MAUVE
            EventType.REACTION -> "✨" to PINK
            EventType.REACTION_REMOVE -> "❌" to RED
            else -> "󱧌" to TEAL // Default message icon
        }

        println()
        // Header Line: ::: #123 UUID
        println("${TEAL}:::${RESET} ${BG_CRUST}${MAUVE}        ${RESET}${YELLOW}#${envelopeNum} ${BASE}${uuid}${RESET}")
        
        // Sender Line
        println("${TEAL}:::${RESET} ${BG_MANTLE}${SKY}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAROON} $senderName")
        
        // ID Line (Sender Number/ID)
        println("${TEAL}:::${RESET} ${BG_BASE}${TEAL}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAUVE} $senderId")
        
        // Destination Line (if applicable)
        if (receiverId.isNotEmpty() && receiverId != senderId) {
             println("${TEAL}:::${RESET} ${BG_SURFACE0}${YELLOW}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${SKY} $receiverId")
        }

        // Time Line
        println("${TEAL}:::${RESET} ${BG_SURFACE1}${TEXT}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${PINK} $time")
        
        // Content Line
        val finalContent = if (refInfo.isNotEmpty()) "$content $refInfo" else content
        println("${TEAL}:::${RESET} ${BG_SURFACE2}${color}  $icon   ${BG_MANTLE}${TEAL} 󰾞 ${RESET} ${BG_SURFACE1}${RED}${finalContent.take(150)}${RESET}")
    }
}
