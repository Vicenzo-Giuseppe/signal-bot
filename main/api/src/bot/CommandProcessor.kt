package signalbot.bot

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess
import signalbot.tools.SignalReactionTools

object CommandProcessor {

    /**
     * Process command and send reply
     */
    fun handleCommand(message: ProcessedMessage, sendReply: (String, String) -> Unit, stopBot: () -> Unit) {
        if (!message.isCommand) return
        
        // Ignorar comandos de mensagens próprias APENAS se não tiver destinatário
        // (comandos enviados para outros chats devem ser processados)
        if (message.isFromMe && message.replyTo.isNullOrEmpty()) {
            log("DEBUG", "Ignoring command from own message without destination", mapOf("text" to message.text))
            return
        }
        
        // Determinar destinatário da resposta
        val replyTarget = message.replyTo ?: message.from

        log("INFO", "${PEACH}${MAUVE} 󰬌󰬟󰬌󰯲  ${PEACH}${RESET}", mapOf("cmd" to message.text.take(20), "replyTo" to replyTarget))

        when {
            message.text == "/status" -> {
                log("DEBUG", "${PEACH}${BG_CRUST}${RED} /status ${RESET}${PEACH}${RESET}", mapOf("from" to message.from))
                sendReply(replyTarget, "🟢 Koog Bot Online!")
            }

            message.text == "/test" -> {
                log("DEBUG", "${PEACH}${BG_CRUST}${RED} /test ${RESET}${PEACH}${RESET}", mapOf("from" to message.from))
                val testMsg = "🧪 Test message - ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))}"
                sendReply(replyTarget, testMsg)
            }

            message.text == "/testereacao" -> {
                log("DEBUG", "${PEACH}${BG_CRUST}${RED} /testereacao ${RESET}${PEACH}${RESET}", mapOf("from" to message.from))
                val testMessage = "Mensagem de teste para reação"
                log("INFO", "Enviando mensagem de teste...")
                sendReply(replyTarget, testMessage)
                
                // Aguarda um pouco para a mensagem ser processada
                Thread.sleep(2000)
                
                log("INFO", "Enviando reação à própria mensagem...")
                sendReply(replyTarget, "✅ Teste de reação concluído")
            }

            message.text == "/help" -> {
                log("DEBUG", "${PEACH}${BG_CRUST}${RED} /help ${RESET}${PEACH}${RESET}", mapOf("from" to message.from))
                val helpText = """
                    📋 Available commands:
                    /status - Check bot status
                    /test - Send test message
                    /help - Show this help
                    /stop - Stop the bot
                """.trimIndent()
                sendReply(replyTarget, helpText)
            }

            message.text == "/stop" -> {
                log("DEBUG", "${PEACH}${BG_CRUST}${RED} /stop ${RESET}${PEACH}${RESET}", mapOf("from" to message.from))
                sendReply(replyTarget, "👋 Goodbye!")
                Thread.sleep(1000)
                stopBot()
                log("WARN", "Stopping Signal-Bot", mapOf("user" to message.from.take(15), "status" to "${RED}🚪${RESET}"))
                Thread.sleep(500)
                exitProcess(0)
            }

            else -> {
                sendReply(replyTarget, "❓ Unknown command. Use /help to see available commands")
            }
        }
    }
}
