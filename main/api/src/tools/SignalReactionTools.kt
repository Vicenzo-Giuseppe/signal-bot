package signalbot.tools

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import signalbot.bot.MessageProcessor
import signalbot.bot.log

/**
 * Signal reaction tools for AI agent
 * Send/remove emoji reactions to messages
 */

/**
 * Tool para enviar reações a mensagens via Signal Messenger
 * Permite que o agente de IA reaja a mensagens com emojis
 */
@LLMDescription("Ferramentas para enviar reações (emojis) a mensagens via Signal Messenger")
class SignalReactionTools(
    private val sendReactionFunction: (recipient: String, emoji: String, targetAuthor: String, targetTimestamp: Long, remove: Boolean) -> Unit
) : ToolSet {

    @Tool
    @LLMDescription("Envia uma reação (emoji) para a última mensagem de um usuário específico no Signal Messenger")
    fun sendReactionToLastMessage(
        @LLMDescription("Número de telefone para quem enviar a reação (normalmente o usuário que te pediu)")
        recipient: String,
        @LLMDescription("Emoji para reagir (ex: 👍, ❤️, 😂, 🔥, etc)")
        emoji: String,
        @LLMDescription("Número de telefone do autor da mensagem que você quer reagir (pode ser diferente do recipient)")
        targetAuthor: String
    ): String {
        return try {


            // Obtém o timestamp da última mensagem do autor
            val timestamp = MessageProcessor.getLastMessageTimestamp(targetAuthor)

            if (timestamp == null) {
                val messages = MessageProcessor.listRecentMessages(targetAuthor, 5)
                log("WARN", "No messages found for target author", mapOf(
                    "targetAuthor" to targetAuthor,
                    "availableMessages" to messages.size.toString()
                ))
                return "Erro: Nenhuma mensagem encontrada de $targetAuthor. Mensagens disponíveis: ${messages.size}"
            }

            log("DEBUG", "Found message timestamp for reaction", mapOf(
                "targetAuthor" to targetAuthor.take(12),
                "timestamp" to timestamp.toString()
            ))

            sendReactionFunction(recipient, emoji, targetAuthor, timestamp, false)
            "✅ Reação $emoji enviada com sucesso para a última mensagem de $targetAuthor"
        } catch (e: Exception) {
            "❌ Erro ao enviar reação: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Envia uma reação (emoji) para uma mensagem específica (N mensagens atrás) de um usuário")
    fun sendReactionToMessage(
        @LLMDescription("Número de telefone para quem enviar a reação")
        recipient: String,
        @LLMDescription("Emoji para reagir (ex: 👍, ❤️, 😂, 🔥, etc)")
        emoji: String,
        @LLMDescription("Número de telefone do autor da mensagem que você quer reagir")
        targetAuthor: String,
        @LLMDescription("Índice da mensagem (0 = última, 1 = penúltima, 2 = antepenúltima, etc)")
        messageIndex: Int = 0
    ): String {
        return try {
            // Obtém o timestamp da mensagem no índice especificado
            val timestamp = MessageProcessor.getMessageTimestamp(targetAuthor, messageIndex)

            if (timestamp == null) {
                val messages = MessageProcessor.listRecentMessages(targetAuthor, 10)
                return "Erro: Mensagem #$messageIndex não encontrada de $targetAuthor. Total de mensagens disponíveis: ${messages.size}"
            }

            sendReactionFunction(recipient, emoji, targetAuthor, timestamp, false)
            "✅ Reação $emoji enviada para mensagem #$messageIndex de $targetAuthor"
        } catch (e: Exception) {
            "❌ Erro ao enviar reação: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("React to ANY envelope (message, typing, receipt). Just need envelope number and emoji.")
    fun sendReactionToEnvelope(
        @LLMDescription("Emoji (ex: 👍, ❤️, 😂, 🔥)")
        emoji: String,
        @LLMDescription("Envelope number INT (ex: 1, 5, 234) - WITHOUT the #")
        envelopeNumber: Long
    ): String {
        return try {
            val info = MessageProcessor.getEnvelopeByNumber(envelopeNumber)
                ?: run {
                    val recent = MessageProcessor.listRecentEnvelopes(5)
                    val available = recent.joinToString(", ") { "#${it.first}" }
                    return "❌ Envelope #$envelopeNumber não existe. Disponíveis: $available"
                }

            val botNumber = MessageProcessor.getAccountNumber() 
                ?: return "❌ Bot number desconhecido"

            // Signal API logic:
            // recipient = who receives the reaction notification
            // targetAuthor = who WROTE the original message
            val (recipient, targetAuthor) = if (info.isSentByBot) {
                // Bot sent this message - reacting to our own message
                val dest = info.destination ?: return "❌ Destination não encontrado"
                dest to botNumber
            } else {
                // Bot received this message - reacting to someone else's message
                info.sender to info.sender
            }

            log("INFO", "🎯 Reagindo ao envelope", mapOf(
                "envelope" to "#$envelopeNumber",
                "emoji" to emoji,
                "recipient" to recipient.take(12),
                "targetAuthor" to targetAuthor.take(12),
                "timestamp" to info.timestamp.toString(),
                "isSentByBot" to info.isSentByBot.toString()
            ))

            sendReactionFunction(recipient, emoji, targetAuthor, info.timestamp, false)
            
            val previewShort = if (info.preview.startsWith("[")) {
                info.preview.take(30)
            } else {
                "\"${info.preview.take(30)}\""
            }
            "✅ $emoji → #$envelopeNumber $previewShort"
            
        } catch (e: Exception) {
            log("ERROR", "Erro ao reagir", mapOf(
                "envelope" to envelopeNumber.toString(),
                "error" to (e.message ?: "unknown")
            ))
            "❌ Erro: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Remove uma reação (emoji) de uma mensagem de um usuário")
    fun removeReaction(
        @LLMDescription("Número de telefone do destinatário no formato internacional (ex: +5519999999999)")
        recipient: String,
        @LLMDescription("Emoji da reação a remover")
        emoji: String,
        @LLMDescription("Número de telefone do autor da mensagem original")
        targetAuthor: String,
        @LLMDescription("Índice da mensagem (0 = última, 1 = penúltima, etc)")
        messageIndex: Int = 0
    ): String {
        return try {
            val timestamp = MessageProcessor.getMessageTimestamp(targetAuthor, messageIndex)

            if (timestamp == null) {
                return "Erro: Mensagem não encontrada para remover reação."
            }

            sendReactionFunction(recipient, emoji, targetAuthor, timestamp, true)
            "Reação $emoji removida com sucesso da mensagem #$messageIndex de $targetAuthor"
        } catch (e: Exception) {
            "Erro ao remover reação: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Lista as últimas mensagens de um usuário com seus timestamps e índices para referência")
    fun listRecentMessages(
        @LLMDescription("Número de telefone do usuário no formato internacional")
        userNumber: String,
        @LLMDescription("Quantidade de mensagens a listar (padrão: 10, máximo: 50)")
        count: Int = 10
    ): String {
        return try {
            val messages = MessageProcessor.listRecentMessages(userNumber, count.coerceAtMost(50))

            if (messages.isEmpty()) {
                return "❌ Nenhuma mensagem encontrada de $userNumber no histórico"
            }

            buildString {
                appendLine("📜 Últimas ${messages.size} mensagens de $userNumber:")
                appendLine()
                messages.forEachIndexed { index, (timestamp, preview) ->
                    val reversedIndex = messages.size - 1 - index
                    appendLine("Índice [$reversedIndex] - Timestamp: $timestamp")
                    appendLine("   Prévia: \"$preview\"")
                    appendLine()
                }
                appendLine("💡 Use o índice [N] para reagir a uma mensagem específica")
            }
        } catch (e: Exception) {
            "❌ Erro ao listar mensagens: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Lista os últimos envelopes recebidos com número do envelope, remetente e conteúdo da mensagem")
    fun listRecentEnvelopes(
        @LLMDescription("Quantidade de envelopes a listar (padrão: 20, máximo: 50)")
        count: Int = 20
    ): String {
        return try {
            val envelopes = MessageProcessor.listRecentEnvelopes(count.coerceAtMost(50))

            if (envelopes.isEmpty()) {
                return "❌ Nenhum envelope encontrado no histórico"
            }

            buildString {
                appendLine("📨 Últimos ${envelopes.size} envelopes:")
                appendLine()
                envelopes.forEach { (envelopeNum, triple) ->
                    val (senderNumber, timestamp, preview) = triple
                    appendLine("Envelope #$envelopeNum")
                    appendLine("   De: $senderNumber")
                    appendLine("   Timestamp: $timestamp")
                    appendLine("   Conteúdo: \"$preview\"")
                    appendLine()
                }
                appendLine("💡 Use 'sendReactionToEnvelope(recipient, emoji, envelopeNumber)' para reagir")
            }
        } catch (e: Exception) {
            "❌ Erro ao listar envelopes: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Envia uma reação (emoji) para as últimas N mensagens enviadas por você (o bot). Útil quando pedirem para reagir a 'todas as suas mensagens'")
    fun sendReactionToMyRecentMessages(
        @LLMDescription("Emoji para reagir (ex: 👍, ❤️, 😂, 🔥, etc)")
        emoji: String,
        @LLMDescription("Quantidade máxima de mensagens para reagir (padrão: 5, máximo: 10 para evitar travamentos)")
        maxMessages: Int = 5
    ): String {
        return try {
            val myMessages = MessageProcessor.listRecentEnvelopes(50)
                .filter { (_, info) -> info.isSentByBot }
                .take(maxMessages.coerceAtMost(10))
            
            if (myMessages.isEmpty()) {
                return "❌ Nenhuma mensagem sua encontrada para reagir"
            }
            
            val botNumber = MessageProcessor.getAccountNumber() 
                ?: return "❌ Bot number desconhecido"
            
            val successCount = myMessages.count { (envelopeNum, info) ->
                runCatching {
                    val recipient = info.destination ?: info.sender
                    sendReactionFunction(recipient, emoji, botNumber, info.timestamp, false)
                }.onFailure { e ->
                    log("ERROR", "Erro ao reagir ao envelope", mapOf(
                        "envelope" to envelopeNum.toString(),
                        "error" to (e.message ?: "unknown")
                    ))
                }.isSuccess
            }
            
            "✅ Reação $emoji enviada para $successCount de ${myMessages.size} mensagens suas."
        } catch (e: Exception) {
            "❌ Erro ao reagir às suas mensagens: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Envia uma reação (emoji) para a última mensagem do bot (auto-reação). Útil quando pedirem para reagir à 'sua última mensagem'")
    fun sendReactionToMyLastMessage(
        @LLMDescription("Emoji para reagir (ex: 👍, ❤️, 😂, 🔥, etc)")
        emoji: String
    ): String {
        val accountNumber = MessageProcessor.getAccountNumber()
        if (accountNumber == null) {
            return "❌ Número da conta do bot não disponível"
        }

        val recentEnvelopes = MessageProcessor.listRecentEnvelopes(20)
        val myLastEnvelope = recentEnvelopes.reversed().find { (_, info) ->
            info.sender == accountNumber && info.isSentByBot
        }

        if (myLastEnvelope != null) {
            val (envelopeNum, info) = myLastEnvelope
            
            log("INFO", "Encontrada mensagem do bot", mapOf(
                "envelope" to "#$envelopeNum",
                "preview" to info.preview,
                "timestamp" to info.timestamp.toString(),
                "isSentByBot" to info.isSentByBot.toString()
            ))

            val recipient = info.destination ?: info.sender
            return try {
                sendReactionFunction(recipient, emoji, accountNumber, info.timestamp, false)
                log("INFO", "✅ Reação enviada para própria mensagem", mapOf(
                    "envelope" to "#$envelopeNum",
                    "emoji" to emoji,
                    "recipient" to recipient.take(12)
                ))
                "✅ Reação enviada com sucesso para envelope #$envelopeNum"
            } catch (e: Exception) {
                log("ERROR", "Erro ao enviar reação", mapOf(
                    "error" to (e.message ?: "unknown"),
                    "envelope" to "#$envelopeNum"
                ))
                "❌ Erro ao enviar reação: ${e.message}"
            }
        }

        // Try alternative lookup by sender only
        val alternativeEnvelope = recentEnvelopes.reversed().find { (_, info) ->
            info.sender == accountNumber
        }

        return if (alternativeEnvelope != null) {
            val (envelopeNum, info) = alternativeEnvelope
            
            log("INFO", "Encontrada mensagem alternativa do bot", mapOf(
                "envelope" to "#$envelopeNum",
                "preview" to info.preview,
                "isSentByBot" to info.isSentByBot.toString()
            ))

            val recipient = info.destination ?: info.sender
            try {
                sendReactionFunction(recipient, emoji, accountNumber, info.timestamp, false)
                "✅ Reação enviada com sucesso para envelope alternativo #$envelopeNum"
            } catch (e: Exception) {
                "❌ Erro ao enviar reação alternativa: ${e.message}"
            }
        } else {
            log("WARN", "❌ Nenhuma mensagem do bot encontrada", mapOf(
                "totalEnvelopes" to recentEnvelopes.size.toString(),
                "accountNumber" to accountNumber
            ))
            "❌ Nenhuma mensagem sua encontrada para reagir"
        }
    }
}
