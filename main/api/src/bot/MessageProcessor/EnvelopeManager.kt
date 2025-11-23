package signalbot.bot.messageprocessor

import signalbot.bot.EnvelopeInfo
import signalbot.bot.log
import signalbot.utils.displayNameFor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Centraliza gestão de envelopes e tracking de números
 */
object EnvelopeManager {
    private val envelopeCounter = AtomicLong(0)
    private val envelopeMap = ConcurrentHashMap<Long, EnvelopeInfo>()
    
    // Fix: Index for fast receipt matching: (destination, timestamp, account) -> envelopeNum (account-safe)
    private val timestampIndex = ConcurrentHashMap<Triple<String, Long, String>, Long>()
    
    // Fix: Index for incoming messages: (account, timestamp, sender) -> envelopeNum
    private val incomingTimestampIndex = ConcurrentHashMap<Triple<String, Long, String>, Long>()
    
    var accountNumber: String? = null
    var manager: org.asamk.signal.manager.Manager? = null

    /**
     * Obtém e incrementa o contador de envelopes
     */
    fun getNextEnvelopeNumber(): Long {
        return envelopeCounter.incrementAndGet()
    }

    /**
     * Cria um novo envelope para mensagens enviadas diretamente
     * Retorna o número do envelope criado
     */
    fun createEnvelopeForSentMessage(
        senderNumber: String,
        timestamp: Long,
        messageText: String,
        destination: String
    ): Long {
        val envelopeNum = getNextEnvelopeNumber()
        storeEnvelope(envelopeNum, EnvelopeInfo(
            sender = destination, // Fix: For sent messages, sender = who we're chatting with (destination)
            timestamp = timestamp,
            preview = messageText.take(50),
            isReactable = true,
            destination = destination,
            isSentByBot = true,
            account = accountNumber ?: "",
            status = "SENT" // Outgoing message starts as SENT
        ))
        return envelopeNum
    }

    /**
     * Armazena metadados do envelope
     */
    fun storeEnvelope(envelopeNum: Long, info: EnvelopeInfo) {
        envelopeMap[envelopeNum] = info
        
        // Fix: Index sent messages for receipt matching (account-safe)
        if (info.isSentByBot && info.destination != null) {
            timestampIndex[Triple(info.destination, info.timestamp, info.account)] = envelopeNum
        } else {
            // Fix: Index incoming messages by (account, timestamp, sender) for multi-account receipt updates
            incomingTimestampIndex[Triple(info.account, info.timestamp, info.sender)] = envelopeNum
        }
    }

    /**
     * Atualiza envelope existente
     */
    fun updateEnvelope(envelopeNum: Long, info: EnvelopeInfo) {
        envelopeMap[envelopeNum] = info
    }

    /**
     * Busca envelope por número
     */
    fun getEnvelopeByNumber(envelopeNum: Long): EnvelopeInfo? = 
        envelopeMap[envelopeNum]

    /**
     * Busca envelope por timestamp usando índice (para receipts)
     * Fix: Now account-safe to prevent cross-account receipt collisions
     */
    fun findEnvelopeByTimestamp(destination: String, timestamp: Long, account: String): Long? {
        // Try index first (fast path) - now account-safe
        val key = Triple(destination, timestamp, account)
        return timestampIndex[key] ?: findBotEnvelopeNearTimestamp(timestamp, destination, account)?.first
    }
    
    /**
     * Busca envelope recebido por timestamp (para multi-account receipt updates)
     * Fix: Finds incoming envelope when receipt source is one of our managed accounts
     */
    fun findIncomingEnvelopeByTimestamp(account: String, sender: String, timestamp: Long): Long? {
        // Try index first (fast path)
        val key = Triple(account, timestamp, sender)
        return incomingTimestampIndex[key] ?: run {
            // Fallback: search with ±10s window
            envelopeMap.entries.find { (_, info) ->
                !info.isSentByBot &&
                info.account == account &&
                info.sender == sender &&
                kotlin.math.abs(info.timestamp - timestamp) < 10000
            }?.key
        }
    }
    
    /**
     * Atualiza status de um envelope
     */
    fun updateEnvelopeStatus(envelopeNum: Long, newStatus: String): EnvelopeInfo? {
        val current = envelopeMap[envelopeNum] ?: return null
        val updated = current.copy(status = newStatus)
        envelopeMap[envelopeNum] = updated
        return updated
    }

    /**
     * Busca envelope enviado pelo bot próximo ao timestamp (±10s)
     * Fix: Now account-aware to prevent cross-account matches
     */
    fun findBotEnvelopeNearTimestamp(timestamp: Long, destination: String? = null, account: String? = null): Pair<Long, EnvelopeInfo>? {
        return envelopeMap.entries.find { (_, info) ->
            info.isSentByBot && 
            (destination == null || info.destination == destination) &&
            (account == null || info.account == account) &&
            kotlin.math.abs(info.timestamp - timestamp) < 10000
        }?.toPair()
    }

    /**
     * Lista envelopes recentes
     */
    fun listRecentEnvelopes(count: Int = 20): List<Pair<Long, EnvelopeInfo>> {
        val snapshot = envelopeMap.entries.toList()
        return snapshot
            .sortedBy { it.key }
            .takeLast(count)
            .map { it.toPair() }
    }

    /**
     * Busca envelopes recebidos de um contato específico
     * Fix: Now account-aware to avoid cross-account noise
     */
    fun getEnvelopesByRecipient(sender: String, account: String? = null): List<EnvelopeInfo> {
        return envelopeMap.values.filter { info ->
            info.sender == sender && 
            !info.isSentByBot && 
            (account == null || info.account == account)
        }
    }

    /**
     * Obtém nome de contato via Manager API (usando account global)
     */
    fun getContactName(identifier: String): String? = 
        manager?.displayNameFor(identifier, accountNumber ?: "")
    
    /**
     * Obtém nome de contato para uma conta específica
     */
    fun getContactName(identifier: String, account: String): String? {
        val mgr = signalbot.bot.SignalBot.getManagerForAccount(account) ?: return null
        return mgr.displayNameFor(identifier, account)
    }
    
    /**
     * Retorna total de envelopes (para performance)
     */
    fun totalEnvelopes(): Long = envelopeCounter.get()

    /**
     * Clear all envelopes (use with caution - loses all multi-account history)
     */
    fun clearAll() {
        val cleared = envelopeMap.size
        envelopeMap.clear()
        timestampIndex.clear()
        incomingTimestampIndex.clear()
        envelopeCounter.set(0)
        
        if (cleared > 0) {
            log("INFO", "Cleared all envelopes", mapOf(
                "count" to cleared.toString()
            ))
        }
    }
    
    /**
     * Fix: Keep envelopes when switching accounts for multi-account persistence
     * Now we maintain envelope history across all accounts instead of clearing
     */
    fun clearForAccount(account: String) {
        // DON'T clear - preserve all account envelopes for multi-account support
        log("DEBUG", "Account switch - keeping envelope history", mapOf(
            "account" to account.take(12),
            "totalEnvelopes" to envelopeMap.size.toString()
        ))
        // No action needed - envelopes are already account-aware via info.account field
    }
}
