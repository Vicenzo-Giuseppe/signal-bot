package signalbot.bot

import signalbot.bot.messageprocessor.*
import org.asamk.signal.manager.api.MessageEnvelope

/**
 * Facade simplificado para processamento de mensagens Signal
 * Delega para módulos especializados em messageprocessor/
 */
object MessageProcessor {
    
    // === CONFIGURAÇÃO ===
    
    fun setAccountNumber(number: String) {
        EnvelopeManager.accountNumber = number
    }

    fun getAccountNumber(): String? {
        return EnvelopeManager.accountNumber
    }

    fun setManager(mgr: org.asamk.signal.manager.Manager) {
        EnvelopeManager.manager = mgr
    }

    // === GESTÃO DE ENVELOPES ===

    fun getNextEnvelopeNumberPublic(): Long {
        return EnvelopeManager.getNextEnvelopeNumber()
    }

    fun createEnvelopeForSentMessage(
        senderNumber: String,
        timestamp: Long,
        messageText: String,
        destination: String
    ): Long {
        val envelopeNum = EnvelopeManager.createEnvelopeForSentMessage(
            senderNumber, timestamp, messageText, destination
        )
        MessageHistory.storeMessageTimestamp(senderNumber, timestamp, messageText)
        return envelopeNum
    }

    fun storeMessageTimestamp(
        senderNumber: String,
        timestamp: Long,
        messagePreview: String,
        envelopeNum: Long? = null,
        isReactable: Boolean = true,
        destination: String? = null,
        isSentByBot: Boolean = false
    ) {
        MessageHistory.storeMessageTimestamp(senderNumber, timestamp, messagePreview)
        
        if (envelopeNum != null) {
            EnvelopeManager.storeEnvelope(envelopeNum, EnvelopeInfo(
                sender = senderNumber,
                timestamp = timestamp,
                preview = messagePreview.take(50),
                isReactable = isReactable,
                destination = destination,
                isSentByBot = isSentByBot,
                account = EnvelopeManager.accountNumber ?: ""
            ))
        }
    }

    fun getEnvelopeByNumber(envelopeNum: Long): EnvelopeInfo? = 
        EnvelopeManager.getEnvelopeByNumber(envelopeNum)

    fun findEnvelopeByTimestamp(senderNumber: String, timestamp: Long): Long? =
        EnvelopeManager.findEnvelopeByTimestamp(senderNumber, timestamp, EnvelopeManager.accountNumber ?: "")

    fun getLastMessageTimestamp(senderNumber: String): Long? {
        return MessageHistory.getLastMessageTimestamp(senderNumber)
    }

    fun getMessageTimestamp(senderNumber: String, index: Int = 0): Long? {
        return MessageHistory.getMessageTimestamp(senderNumber, index)
    }

    fun listRecentMessages(senderNumber: String, count: Int = 10): List<Pair<Long, String>> {
        return MessageHistory.listRecentMessages(senderNumber, count)
    }

    fun listRecentEnvelopes(count: Int = 20): List<Pair<Long, EnvelopeInfo>> =
        EnvelopeManager.listRecentEnvelopes(count)

    // === FORMATAÇÃO E CONTEXTO ===

    fun getRawEnvelopeOutput(count: Int = 10): String {
        val envelopes = EnvelopeManager.listRecentEnvelopes(count)
        return EnvelopeFormatters.getRawEnvelopeOutput(envelopes)
    }

    fun getStructuredEnvelopeContext(count: Int = 15): String {
        val envelopes = EnvelopeManager.listRecentEnvelopes(count)
        return EnvelopeFormatters.getStructuredEnvelopeContext(envelopes)
    }

    fun getEventsContextForAI(count: Int = 30): String {
        val envelopes = EnvelopeManager.listRecentEnvelopes(count)
        return EnvelopeFormatters.getEventsContextForAI(envelopes)
    }

    fun getCompactEventsForAI(count: Int = 50): String {
        val envelopes = EnvelopeManager.listRecentEnvelopes(count)
        return EnvelopeFormatters.getCompactEventsForAI(envelopes)
    }

    // === HISTÓRICO DE LOGS ===

    fun addDaemonLog(log: String) {
        MessageHistory.addDaemonLog(log)
    }

    fun getRecentDaemonLogs(limit: Int = 20): String {
        return MessageHistory.getRecentDaemonLogs(limit)
    }

    fun clearDaemonLogs() {
        MessageHistory.clearDaemonLogs()
    }

    // === PROCESSAMENTO DE ENVELOPES ===

    fun processMessageEnvelope(envelope: MessageEnvelope, account: String): ProcessedMessage? {
        return ProcessorHandlers.processMessageEnvelope(envelope, account)
    }

    fun processTypingIndicator(envelope: MessageEnvelope, account: String): String? {
        return ProcessorHandlers.processTypingIndicator(envelope, account)
    }

    fun processReceipt(envelope: MessageEnvelope, account: String): String? {
        return ProcessorHandlers.processReceipt(envelope)
    }

    fun processSyncMessage(envelope: MessageEnvelope, account: String): ProcessedMessage? {
        return ProcessorHandlers.processSyncMessage(envelope)
    }

    fun processSyncSentMessage(envelope: MessageEnvelope, account: String): ProcessedMessage? {
        return ProcessorHandlers.processSyncSentMessage(envelope, account)
    }

    fun processRemoteDelete(envelope: MessageEnvelope, account: String): String? {
        return ProcessorHandlers.processRemoteDelete(envelope, account)
    }

    fun processReaction(envelope: MessageEnvelope, account: String): String? {
        return ProcessorHandlers.processReaction(envelope, account)
    }
}
