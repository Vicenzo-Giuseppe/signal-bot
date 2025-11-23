package signalbot.tools

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import signalbot.bot.MessageProcessor
import signalbot.bot.log

/**
 * Ferramentas para apagar mensagens do bot via Signal
 */
@LLMDescription("Ferramentas para apagar mensagens enviadas pelo bot no Signal")
class SignalDeleteTools(
    private val deleteMessageFunction: (targetTimestamp: Long, recipients: Set<String>) -> Unit
) : ToolSet {

    @Tool
    @LLMDescription("Apaga a última mensagem enviada pelo bot (você)")
    fun deleteMyLastMessage(): String {
        return try {
            val accountNumber = MessageProcessor.getAccountNumber()
            if (accountNumber == null) {
                return "❌ Número da conta do bot não disponível"
            }

            // Procura última mensagem enviada pelo bot
            val recentEnvelopes = MessageProcessor.listRecentEnvelopes(20)
            val myLastEnvelope = recentEnvelopes.reversed().find { (_, info) ->
                info.sender == accountNumber && info.isSentByBot
            }

            if (myLastEnvelope != null) {
                val (envelopeNum, info) = myLastEnvelope
                
                log("INFO", "🗑️ Apagando última mensagem do bot", mapOf(
                    "envelope" to "#$envelopeNum",
                    "preview" to info.preview.take(30),
                    "timestamp" to info.timestamp.toString()
                ))

                val recipient = info.destination ?: info.sender
                deleteMessageFunction(info.timestamp, setOf(recipient))
                
                "✅ Última mensagem apagada: #$envelopeNum \"${info.preview.take(30)}\""
            } else {
                log("WARN", "Nenhuma mensagem do bot encontrada para apagar")
                "❌ Nenhuma mensagem sua encontrada para apagar"
            }
        } catch (e: Exception) {
            log("ERROR", "Erro ao apagar mensagem", mapOf("error" to (e.message ?: "unknown")))
            "❌ Erro ao apagar mensagem: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Apaga uma mensagem específica do bot pelo número do envelope")
    fun deleteMyMessage(
        @LLMDescription("Número do envelope da mensagem a apagar (ex: 42)")
        envelopeNumber: Long
    ): String {
        return try {
            val botNumber = MessageProcessor.getAccountNumber() ?: return "❌ Bot number desconhecido"
            val envelopeData = MessageProcessor.getEnvelopeByNumber(envelopeNumber)

            if (envelopeData == null) {
                return "❌ Envelope #$envelopeNumber não existe"
            }

            // Verifica se é mensagem do bot
            if (!envelopeData.isSentByBot || envelopeData.sender != botNumber) {
                return "❌ Envelope #$envelopeNumber não é uma mensagem sua (do bot)"
            }

            log("INFO", "🗑️ Apagando mensagem do bot", mapOf(
                "envelope" to "#$envelopeNumber",
                "preview" to envelopeData.preview.take(30),
                "timestamp" to envelopeData.timestamp.toString()
            ))

            val recipient = envelopeData.destination ?: envelopeData.sender
            deleteMessageFunction(envelopeData.timestamp, setOf(recipient))
            
            "✅ Mensagem #$envelopeNumber apagada: \"${envelopeData.preview.take(30)}\""

        } catch (e: Exception) {
            log("ERROR", "Erro ao apagar mensagem", mapOf(
                "envelope" to envelopeNumber.toString(),
                "error" to (e.message ?: "unknown")
            ))
            "❌ Erro ao apagar mensagem: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Apaga as últimas N mensagens enviadas pelo bot")
    fun deleteMyRecentMessages(
        @LLMDescription("Quantidade de mensagens a apagar (padrão: 5, máximo: 10)")
        maxMessages: Int = 5
    ): String {
        return try {
            val botNumber = MessageProcessor.getAccountNumber() ?: return "❌ Bot number desconhecido"
            val recentEnvelopes = MessageProcessor.listRecentEnvelopes(50)
            
            // Filtra apenas mensagens enviadas pelo bot
            val myMessages = recentEnvelopes
                .filter { (_, info) -> info.isSentByBot }
                .take(maxMessages.coerceAtMost(10))
            
            if (myMessages.isEmpty()) {
                return "❌ Nenhuma mensagem sua encontrada para apagar"
            }
            
            val successCount = myMessages.count { (envelopeNum, info) ->
                runCatching {
                    val recipient = info.destination ?: info.sender
                    deleteMessageFunction(info.timestamp, setOf(recipient))
                    log("INFO", "✅ Mensagem apagada", mapOf(
                        "envelope" to "#$envelopeNum",
                        "preview" to info.preview.take(30)
                    ))
                }.onFailure { e ->
                    log("ERROR", "Erro ao apagar envelope", mapOf(
                        "envelope" to envelopeNum.toString(),
                        "error" to (e.message ?: "unknown")
                    ))
                }.isSuccess
            }
            
            "✅ $successCount de ${myMessages.size} mensagens apagadas"
        } catch (e: Exception) {
            "❌ Erro ao apagar mensagens: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Lista as últimas mensagens do bot que podem ser apagadas")
    fun listMyDeletableMessages(
        @LLMDescription("Quantidade de mensagens a listar (padrão: 10)")
        count: Int = 10
    ): String {
        return try {
            val botNumber = MessageProcessor.getAccountNumber() ?: return "❌ Bot number desconhecido"
            val recentEnvelopes = MessageProcessor.listRecentEnvelopes(50)
            
            val myMessages = recentEnvelopes
                .filter { (_, info) -> info.isSentByBot }
                .take(count)
            
            if (myMessages.isEmpty()) {
                return "❌ Nenhuma mensagem sua encontrada"
            }
            
            buildString {
                appendLine("🗑️ Suas mensagens que podem ser apagadas:")
                appendLine()
                myMessages.forEach { (envelopeNum, info) ->
                    appendLine("Envelope #$envelopeNum")
                    appendLine("   Para: ${info.destination ?: info.sender}")
                    appendLine("   Conteúdo: \"${info.preview.take(50)}\"")
                    appendLine()
                }
                appendLine("💡 Use 'deleteMyMessage(envelopeNumber)' para apagar")
            }
        } catch (e: Exception) {
            "❌ Erro ao listar mensagens: ${e.message}"
        }
    }
}
