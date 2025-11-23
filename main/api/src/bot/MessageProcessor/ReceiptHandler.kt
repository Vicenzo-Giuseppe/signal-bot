package signalbot.bot.messageprocessor

import signalbot.bot.SignalBot
import signalbot.bot.events.EventBus
import signalbot.bot.events.EnvelopeEvent
import signalbot.bot.log
import signalbot.utils.bestId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.asamk.signal.manager.api.MessageEnvelope

/**
 * Handles receipt messages (delivery, read, viewed) and updates envelope statuses
 */
object ReceiptHandler {
    
    /**
     * Process a receipt message and update the corresponding envelope's status
     * Returns the envelope number that was updated, or null if none
     */
    fun processReceipt(envelope: MessageEnvelope, account: String): Long? {
        val receipt = envelope.receipt().orElse(null) ?: return null
        
        val type = when (receipt.type) {
            MessageEnvelope.Receipt.Type.DELIVERY -> "DELIVERED"
            MessageEnvelope.Receipt.Type.READ -> "READ"
            MessageEnvelope.Receipt.Type.VIEWED -> "READ" // Treat viewed as read
            else -> {
                log("WARN", "Unknown receipt type", mapOf("account" to account.take(12)))
                return null
            }
        }
        
        // Get the sender of the receipt (the person who received our message)
        // Use bestId() to handle phone vs UUID mismatches
        val sourceAddr = envelope.sourceAddress().orElse(null)
        val source = sourceAddr?.bestId()
        
        if (source == null) {
            log("DEBUG", "Receipt without sourceAddress; using timestamp-only matching", mapOf(
                "type" to type,
                "timestamps" to receipt.timestamps().size.toString()
            ))
        }
        // Removed redundant info log here as we will log the full envelope later
        
        // Process each timestamp in the receipt
        var lastUpdatedEnvelope: Long? = null

        for (timestamp in receipt.timestamps()) {
            log("DEBUG", "🔍 Looking for envelope", mapOf(
                "destination" to (source?.take(12) ?: "unknown"),
                "timestamp" to timestamp.toString()
            ))
            
            // Fix: Try exact match first (account-safe), then fallback to timestamp-only
            val envNum: Long? = if (source != null) {
                EnvelopeManager.findEnvelopeByTimestamp(source, timestamp, account)
            } else {
                null
            } ?: EnvelopeManager.findBotEnvelopeNearTimestamp(timestamp, account = account)?.first
            
            if (envNum != null) {
                log("INFO", "✅ Envelope found for receipt!", mapOf(
                    "envelope" to envNum.toString(),
                    "timestamp" to timestamp.toString()
                ))
                
                val current = EnvelopeManager.getEnvelopeByNumber(envNum)
                if (current != null) {
                    log("DEBUG", "Current envelope status", mapOf(
                        "envelope" to envNum.toString(),
                        "currentStatus" to current.status,
                        "newStatus" to type
                    ))
                    
                    // Only upgrade status, never downgrade (SENT -> DELIVERED -> READ)
                    val shouldUpdate = when {
                        current.status == "SENT" && type != "SENT" -> true
                        current.status == "DELIVERED" && type == "READ" -> true
                        else -> false
                    }
                    
                    if (shouldUpdate) {
                        val updated = EnvelopeManager.updateEnvelopeStatus(envNum, type)
                        
                        if (updated != null) {
                            lastUpdatedEnvelope = envNum // Store for return

                            log("INFO", "✅ Updated envelope status via receipt", mapOf(
                                "envelope" to envNum.toString(),
                                "oldStatus" to current.status,
                                "newStatus" to type,
                                "from" to (source?.take(12) ?: "unknown")
                            ))
                            
                            // Broadcast updated envelope via SSE
                            broadcastEnvelopeUpdate(envNum, updated)
                            
                            // Fix: Multi-account receipt update - ONLY if we updated the sent envelope
                            // also update their incoming envelope (account=source, sender=account, timestamp)
                            if (source != null && SignalBot.getManagerForAccount(source) != null) {
                                val incomingEnv = EnvelopeManager.findIncomingEnvelopeByTimestamp(
                                    account = source,      // B (the reader/receipt sender)
                                    sender = account,      // A (original sender, us)
                                    timestamp = timestamp
                                )
                                
                                if (incomingEnv != null) {
                                    val incomingCurrent = EnvelopeManager.getEnvelopeByNumber(incomingEnv)
                                    if (incomingCurrent != null) {
                                        val shouldUpdateIncoming = when {
                                            incomingCurrent.status == "SENT" && type != "SENT" -> true
                                            incomingCurrent.status == "DELIVERED" && type == "READ" -> true
                                            else -> false
                                        }
                                        
                                        if (shouldUpdateIncoming) {
                                            val updatedIncoming = EnvelopeManager.updateEnvelopeStatus(incomingEnv, type)
                                            if (updatedIncoming != null) {
                                                log("INFO", "✅ Updated incoming envelope for managed account", mapOf(
                                                    "envelope" to incomingEnv.toString(),
                                                    "account" to source.take(12),
                                                    "oldStatus" to incomingCurrent.status,
                                                    "newStatus" to type
                                                ))
                                                broadcastEnvelopeUpdate(incomingEnv, updatedIncoming)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        log("WARN", "⚠️ Receipt ignored (would downgrade or same status)", mapOf(
                            "envelope" to envNum.toString(),
                            "currentStatus" to current.status,
                            "receiptType" to type
                        ))
                    }
                } else {
                    log("ERROR", "❌ Envelope exists but getEnvelopeByNumber returned null", mapOf(
                        "envelope" to envNum.toString()
                    ))
                }
            } else {
                log("WARN", "❌ Receipt for unknown envelope", mapOf(
                    "from" to (source?.take(12) ?: "unknown"),
                    "timestamp" to timestamp.toString(),
                    "type" to type
                ))
                
                // Debug: show what's in timestampIndex (account-aware)
                if (source != null) {
                    log("DEBUG", "Available envelopes for destination", mapOf(
                        "destination" to source.take(12),
                        "count" to EnvelopeManager.getEnvelopesByRecipient(source, account).size.toString()
                    ))
                }
            }
        }
        return lastUpdatedEnvelope
    }
    
    /**
     * Broadcast envelope status update via SSE
     */
    private fun broadcastEnvelopeUpdate(number: Long, info: signalbot.bot.EnvelopeInfo) {
        try {
            val event = EnvelopeEvent(
                number = number,
                sender = info.sender,
                preview = info.preview,
                timestamp = info.timestamp,
                isSentByBot = info.isSentByBot,
                canReact = info.isReactable,
                destination = info.destination,
                messageType = info.messageType,
                account = info.account,  // Use account from envelope info, not parameter
                status = info.status
            )
            
            val json = Json.encodeToString(event)
            EventBus.broadcast("envelope", json)
            
            log("INFO", "📡 SSE broadcast sent", mapOf(
                "envelope" to number.toString(),
                "status" to info.status,
                "destination" to (info.destination ?: "null")
            ))
            
        } catch (e: Exception) {
            log("ERROR", "Failed to broadcast envelope update", mapOf(
                "envelope" to number.toString(),
                "error" to (e.message ?: "unknown")
            ))
        }
    }
}
