package signalbot.tools

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import org.asamk.signal.manager.Manager
import org.asamk.signal.manager.api.RecipientIdentifier

/**
 * Ferramentas para gerenciar contatos e informações do Signal Messenger
 * Permite que o agente de IA obtenha informações sobre contatos
 */
@LLMDescription("Ferramentas para consultar informações de contatos do Signal Messenger")
class SignalContactsTools(
    private val manager: Manager
) : ToolSet {

    @Tool
    @LLMDescription("Obtém o nome de um contato a partir do número de telefone")
    fun getContactName(
        @LLMDescription("Número de telefone no formato internacional (ex: +5519999999999)")
        phoneNumber: String
    ): String {
        return try {
            val recipientId = RecipientIdentifier.Single.fromString(phoneNumber, null)

            val contactName = manager.getContactOrProfileName(recipientId)

            if (contactName != null && contactName.isNotEmpty()) {
                "👤 $phoneNumber: $contactName"
            } else {
                "Contato não encontrado para o número $phoneNumber"
            }
        } catch (e: Exception) {
            "Erro ao buscar nome do contato: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Retorna informações sobre a própria conta Signal rodando")
    fun getAccountInfo(): String {
        return try {
            val selfNumber = manager.getSelfNumber()

            """
            📱 Informações da Conta:

            • Número: $selfNumber
            • Status: Conectado e operacional
            """.trimIndent()
        } catch (e: Exception) {
            "Erro ao obter informações da conta: ${e.message}"
        }
    }

    @Tool
    @LLMDescription("Obtém informações básicas sobre grupos e contatos")
    fun getGroupsInfo(): String {
        return try {
            """
            📊 Informações de Grupos e Contatos:

            • Esta função será expandida futuramente
            • Use getAccountInfo() para informações da conta
            """.trimIndent()
        } catch (e: Exception) {
            "Erro ao obter informações: ${e.message}"
        }
    }
}
