package signalbot.bot

import java.time.Instant

/**
 * Metadata for a Signal message envelope
 * Replaces the old Sextuple/Quintuple/Quadruple mess
 */
data class EnvelopeInfo(
    val sender: String,           // Who sent it (phone/UUID)
    val timestamp: Long,          // Message timestamp in millis
    val preview: String,          // Message preview (first 50 chars)
    val isReactable: Boolean = false,     // Can we react to this envelope?
    val destination: String? = null,      // Who received it (for bot messages)
    val isSentByBot: Boolean = false,     // true = bot sent, false = bot received
    val messageType: String = "message",  // "message", "sync", "sync_message"
    val account: String,                  // Account that owns this envelope
    val status: String = "SENT"           // Message status: "SENT", "DELIVERED", "READ"
) {
    /** Human-readable timestamp */
    val instant: Instant get() = Instant.ofEpochMilli(timestamp)
}

/**
 * Processed incoming/outgoing message
 */
data class ProcessedMessage(
    val from: String,              // Sender identifier (best available)
    val fromNumber: String?,       // Sender phone number
    val fromUuid: String?,         // Sender UUID
    val to: String,                // Recipient identifier
    val toNumber: String?,         // Recipient phone number
    val text: String,              // Message text
    val timestamp: Instant,        // Message timestamp
    val timestampMillis: Long,     // Timestamp in millis
    val isCommand: Boolean,        // Starts with / ?
    val replyTo: String? = null,   // Where to send replies (for incoming: from, for sync: to)
    val isFromMe: Boolean = false  // true if sent by bot account
)

/**
 * Contact identification info
 */
data class ContactInfo(
    val number: String?,
    val uuid: String?,
    val identifier: String
)
