package signalbot.bot

import java.util.concurrent.ConcurrentHashMap

/**
 * Authentication and authorization module for Signal-Bot
 * Handles authorization checks, duplicate prevention, and self-message handling
 */
object Auth {
    // Cache for processed envelopes (automatically cleaned)
    private val processedEnvelopes = ConcurrentHashMap<String, Long>()
    private const val ENVELOPE_CACHE_TTL = 300_000L // 5 minutes in ms

    // Authorized numbers (set at start)
    private val authorizedNumbers = mutableSetOf<String>()

    // Authorized UUIDs (for link-account mode)
    private val authorizedUuids = mutableSetOf<String>()

    /**
     * Adds an authorized number to execute commands
     */
    fun setAuthorizedNumber(number: String) {
        authorizedNumbers.add(number)
        log("INFO", "${SKY}󰺙  ${TEAL}${RESET}", mapOf("󰄜 " to number))
    }

    /**
     * Adds multiple authorized numbers at once
     */
    fun setAuthorizedNumbers(numbers: List<String>) {
        numbers.forEach { number ->
            authorizedNumbers.add(number)
            log("INFO", "${SKY}󰺙  ${TEAL}${RESET}", mapOf("󰄜 " to number))
        }
    }

    /**
     * Adds authorized UUID (for link-account mode)
     */
    fun addAuthorizedUuid(uuid: String) {
        authorizedUuids.add(uuid)
        log("DEBUG", "${RED}󰻾 ${TEAL}${RESET}", mapOf("󰻾 " to uuid.take(8)))
    }

    /**
     * Checks if sender is authorized to execute commands
     */
    fun isAuthorized(sender: String): Boolean {
        // If no authorized numbers, deny all (secure by default)
        if (authorizedNumbers.isEmpty()) return false

        // Cleanup old cache
        cleanupOldEnvelopes()

        val senderClean = sender.replace("[^+0-9]".toRegex(), "")

        // Check by phone number against all authorized numbers
        val isPhoneAuthorized = authorizedNumbers.any { authNum ->
            val authorizedClean = authNum.replace("[^+0-9]".toRegex(), "")
            senderClean == authorizedClean || sender == authNum
        }

        // Check by UUID
        val isUuidAuthorized = authorizedUuids.contains(sender)

        return isPhoneAuthorized || isUuidAuthorized
    }

    /**
     * Checks if it's a message sent by itself
     */
    fun isSelfMessage(sender: String, account: String): Boolean {
        val senderClean = sender.replace("[^+0-9]".toRegex(), "")
        val accountClean = account.replace("[^+0-9]".toRegex(), "")
        return senderClean == accountClean || sender == account
    }

    /**
     * Checks if it's a duplicate envelope
     * Uses combination of sender, content and timestamp to create unique ID
     */
    fun isDuplicateEnvelope(sender: String, content: String, timestamp: String? = null): Boolean {
        val envelopeId = createEnvelopeId(sender, content, timestamp)
        val now = System.currentTimeMillis()

        // Check if already processed recently
        val lastProcessed = processedEnvelopes[envelopeId]
        if (lastProcessed != null && (now - lastProcessed) < ENVELOPE_CACHE_TTL) {
            log("DEBUG", "Duplicate envelope detected", mapOf(
                "󰻾" to envelopeId.take(20),
                "age" to "${now - lastProcessed}ms"
            ))
            return true
        }

        // Register this envelope as processed
        processedEnvelopes[envelopeId] = now
        return false
    }

    /**
     * Creates unique ID for envelope
     */
    private fun createEnvelopeId(sender: String, content: String, timestamp: String?): String {
        val contentHash = content.hashCode().toString(16).take(8)
        val timePart = timestamp?.take(16) ?: ""
        return "${sender.take(20)}-${contentHash}-${timePart}"
    }

    /**
     * Cleans old envelopes from cache
     */
    private fun cleanupOldEnvelopes() {
        val now = System.currentTimeMillis()
        val toRemove = processedEnvelopes.entries
            .filter { now - it.value > ENVELOPE_CACHE_TTL }
            .map { it.key }
            .toList()

        toRemove.forEach { processedEnvelopes.remove(it) }

        if (toRemove.isNotEmpty()) {
            log("DEBUG", "Envelope cache cleaned", mapOf("removed" to toRemove.size.toString()))
        }
    }

    /**
     * Returns authentication system statistics
     */
    fun getStats(): Map<String, Any> {
        return mapOf(
            "authorized_numbers" to authorizedNumbers.joinToString(","),
            "authorized_uuids" to authorizedUuids.size,
            "processed_envelopes" to processedEnvelopes.size,
            "cache_ttl_minutes" to (ENVELOPE_CACHE_TTL / 60_000L)
        )
    }

    /**
     * Clears envelope cache (useful for tests)
     */
    fun clearCache() {
        val size = processedEnvelopes.size
        processedEnvelopes.clear()
        log("INFO", "Envelope cache cleared", mapOf("was_size" to size.toString()))
    }
}
