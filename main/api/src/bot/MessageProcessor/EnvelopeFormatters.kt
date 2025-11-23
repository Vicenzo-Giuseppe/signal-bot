package signalbot.bot.messageprocessor

import signalbot.bot.EnvelopeInfo
import signalbot.bot.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Formatação visual de envelopes para terminal e IA
 */
object EnvelopeFormatters {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    /**
     * Output visual raw dos envelopes recentes (estilo terminal)
     */
    fun getRawEnvelopeOutput(envelopes: List<Pair<Long, EnvelopeInfo>>): String {
        if (envelopes.isEmpty()) return ""

        return buildString {
            envelopes.forEach { (envelopeNum, info) ->
                val isBot = info.isSentByBot
                val direction = if (isBot) VisualLogger.Direction.OUTGOING else VisualLogger.Direction.INCOMING
                
                val senderName = if (isBot) "Você (Bot)" else (EnvelopeManager.getContactName(info.sender) ?: "User")
                val receiverName = if (!isBot) "Você (Bot)" else (EnvelopeManager.getContactName(info.destination ?: "") ?: "User")
                
                val eventType = when {
                    info.preview.contains("[Reaction: remove") -> VisualLogger.EventType.REACTION_REMOVE
                    info.preview.contains("[Reaction:") -> VisualLogger.EventType.REACTION
                    info.preview.contains("[Receipt: READ") -> VisualLogger.EventType.RECEIPT_READ
                    info.preview.contains("[Receipt:") -> VisualLogger.EventType.RECEIPT
                    info.preview.contains("[Typing") -> VisualLogger.EventType.TYPING
                    info.preview.contains("Remote Delete") -> VisualLogger.EventType.DELETE
                    info.preview.startsWith("/") -> VisualLogger.EventType.COMMAND
                    else -> VisualLogger.EventType.MESSAGE
                }

                val time = runCatching { info.instant.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss")) }.getOrElse { "??:??" }
                
                val uuid = info.sender.takeLast(8)
                val displayName = if (info.isSentByBot) {
                    "Você (Bot)"
                } else {
                    EnvelopeManager.getContactName(info.sender) ?: "User-${info.sender.takeLast(4)}"
                }

                appendLine()
                appendLine("${TEAL}:::${RESET} ${BG_CRUST}${MAUVE}        ${RESET}${YELLOW}#${envelopeNum} ${BASE}${uuid}${RESET}")
                appendLine("${TEAL}:::${RESET} ${BG_MANTLE}${SKY}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAROON} $displayName")
                appendLine("${TEAL}:::${RESET} ${BG_BASE}${TEAL}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAUVE} ${info.sender}")
                
                if (info.destination != null && info.destination != info.sender) {
                    appendLine("${TEAL}:::${RESET} ${BG_SURFACE0}${YELLOW}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${SKY} ${info.destination}")
                }
                
                appendLine("${TEAL}:::${RESET} ${BG_SURFACE1}${TEXT}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${PINK} $time")
                appendLine("${TEAL}:::${RESET} ${BG_SURFACE2}${PEACH}  󱧌   ${BG_MANTLE}${TEAL} 󰾞 ${RESET} ${BG_SURFACE1}${RED}${info.preview.take(150)}${RESET}")
            }
        }
    }


    /**
     * Contexto estruturado de envelopes para IA (mostra enviado/recebido)
     */
    fun getStructuredEnvelopeContext(envelopes: List<Pair<Long, EnvelopeInfo>>): String {
        if (envelopes.isEmpty()) return "Nenhum envelope no histórico ainda."

        val botNumber = EnvelopeManager.accountNumber ?: "desconhecido"

        return buildString {
            appendLine("╔═══════════════════════════════════════════════════════════════")
            appendLine("║ HISTÓRICO DE ENVELOPES (últimos ${envelopes.size})")
            appendLine("╚═══════════════════════════════════════════════════════════════")
            appendLine()

            envelopes.forEach { (envelopeNum, info) ->
                val time = runCatching {
                    info.instant.atZone(ZoneId.systemDefault()).format(timeFormatter)
                }.getOrElse { "??:??:??" }

                val direction = if (info.isSentByBot) "ENVIADA POR VOCÊ (BOT)" else "RECEBIDA"
                val displayName = if (info.isSentByBot) {
                    "Bot"
                } else {
                    EnvelopeManager.getContactName(info.sender) ?: "User-${info.sender.takeLast(4)}"
                }

                appendLine("Envelope #$envelopeNum [$direction]")
                appendLine("  Horário: $time")

                if (info.isSentByBot) {
                    appendLine("  De: Você (Bot: $botNumber)")
                    appendLine("  Para: ${info.destination ?: info.sender}")
                } else {
                    appendLine("  De: $displayName (${info.sender})")
                    appendLine("  Para: Você (Bot)")
                }

                appendLine("  Conteúdo: \"${info.preview.take(100)}\"")
                appendLine()
            }

            val sentByBot = envelopes.count { it.second.isSentByBot }
            val received = envelopes.size - sentByBot

            appendLine("─────────────────────────────────────────────────────────────")
            appendLine("Resumo: $sentByBot enviadas por você | $received recebidas")
            appendLine("─────────────────────────────────────────────────────────────")
        }
    }

    /**
     * Contexto completo de eventos para IA
     */
    fun getEventsContextForAI(envelopes: List<Pair<Long, EnvelopeInfo>>): String {
        if (envelopes.isEmpty()) return "Nenhum evento recente."

        return buildString {
            appendLine("═══════════════════════════════════════════════════")
            appendLine("TODOS OS EVENTOS RECENTES (últimos ${envelopes.size})")
            appendLine("═══════════════════════════════════════════════════")

            envelopes.forEach { (envelopeNum, info) ->
                val time = runCatching {
                    info.instant.atZone(ZoneId.systemDefault()).format(timeFormatter)
                }.getOrElse { "??:??:??" }

                val (eventType, eventEmoji) = when {
                    info.preview.startsWith("[Reaction:") -> {
                        val emoji = Regex("""Reaction: (add|remove) (\S+) """)
                            .find(info.preview)?.groupValues?.getOrNull(2) ?: "❤️"
                        "Reação" to emoji
                    }
                    info.preview.contains("[Typing indicator]") -> "Digitando" to "💬"
                    info.preview.contains("[Receipt: DELIVERY]") -> "Entregue" to "✓"
                    info.preview.contains("[Receipt: READ]") -> "Lido" to "👁"
                    info.preview.contains("[Sync message]") -> "Sync" to "🔄"
                    info.isSentByBot -> "Enviado por você" to "📤"
                    else -> "Recebido" to "📥"
                }

                val displayName = if (info.isSentByBot) {
                    "Bot"
                } else {
                    EnvelopeManager.getContactName(info.sender) ?: "User-${info.sender.takeLast(4)}"
                }

                val direction = if (info.isSentByBot) {
                    "$displayName → ${info.destination?.takeLast(4) ?: "?"}"
                } else {
                    "$displayName → Bot"
                }
                
                if (!info.preview.startsWith("[")) {
                    appendLine("#$envelopeNum [$time] $eventEmoji $eventType: $direction")
                    appendLine("    \"${info.preview.take(60)}\"")
                } else {
                    appendLine("#$envelopeNum [$time] $eventEmoji $eventType: $direction - ${info.preview.take(40)}")
                }
            }
            
            appendLine("═══════════════════════════════════════════════════")
            appendLine("Use #NUM para reagir a qualquer envelope acima")
        }
    }

    /**
     * Versão super compacta de envelopes para economia de tokens
     */
    fun getCompactEventsForAI(envelopes: List<Pair<Long, EnvelopeInfo>>): String {
        if (envelopes.isEmpty()) return "Vazio"

        return buildString {
            envelopes.forEach { (num, info) ->
                val dir = if (info.isSentByBot) "→" else "←"
                val type = when {
                    info.preview.contains("[Typing") -> "💬"
                    info.preview.contains("DELIVERY") -> "✓"
                    info.preview.contains("READ") -> "👁"
                    info.preview.startsWith("[Reaction:") -> {
                        Regex("""Reaction: (add|remove) (\S+) """)
                            .find(info.preview)?.groupValues?.getOrNull(2) ?: "❤️"
                    }
                    info.preview.startsWith("[") -> "🔄"
                    else -> "💬"
                }
                append("#$num$dir$type ")
                if (!info.preview.startsWith("[")) append("\"${info.preview.take(20)}...\" ")
            }
        }
    }
}
