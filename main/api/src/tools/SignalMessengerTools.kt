package signalbot.tools

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/**
 * Tool para enviar mensagens via Signal Messenger
 * Permite que o agente de IA envie mensagens para usuários do Signal
 */
@LLMDescription("Ferramentas para enviar mensagens via Signal Messenger")
class SignalMessengerTools(
    private val sendMessageFunction: (recipient: String, message: String) -> Unit
) : ToolSet {

    @Tool
    @LLMDescription("Envia uma mensagem de texto para um usuário do Signal Messenger")
    fun sendMessage(
        @LLMDescription("Número de telefone do destinatário no formato internacional (ex: +5519999999999)")
        recipient: String,
        @LLMDescription("Texto da mensagem a ser enviada")
        message: String
    ): String {
        return try {
            sendMessageFunction(recipient, message)
            "Mensagem enviada com sucesso para $recipient"
        } catch (e: Exception) {
            "Erro ao enviar mensagem: ${e.message}"
        }
    }
}
