package signalbot.bot.messageprocessor

import signalbot.bot.*
import signalbot.utils.*
import signalbot.api.SyncEventBuffer
import signalbot.bot.events.EventBus
import signalbot.bot.events.EnvelopeEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.asamk.signal.manager.api.MessageEnvelope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import signalbot.bot.messageprocessor.EnvelopeFormatters

/**
 * Handlers para processar diferentes tipos de envelopes Signal
 */
object ProcessorHandlers {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Processa envelope de mensagem recebida
     */
    fun processMessageEnvelope(envelope: MessageEnvelope, account: String): ProcessedMessage? {
        return try {
            val data = envelope.data().unwrap() ?: return null
            val messageText = data.body().unwrap() ?: return null

            val sender = envelope.sourceAddress.unwrap() ?: return null
            val senderNumber = sender.numberOrNull()
            val senderUuid = sender.uuidStringOrNull()
            val from = sender.bestId()

            val to = account
            val destinationNumber = account
            val timestamp = Instant.ofEpochMilli(envelope.timestamp)
            val timestampMillis = envelope.timestamp
            val isCommand = messageText.startsWith("/")

            val processed = ProcessedMessage(
                from = from,
                fromNumber = senderNumber,
                fromUuid = senderUuid,
                to = to,
                toNumber = destinationNumber,
                text = messageText,
                timestamp = timestamp,
                timestampMillis = timestampMillis,
                isCommand = isCommand,
                replyTo = from,  // Responder para quem enviou
                isFromMe = false  // Mensagem recebida
            )

            val envelopeNum = logProcessedMessage(processed)

            val senderId = senderNumber ?: senderUuid ?: from

            // Always store and broadcast, even for UUID-only senders
            MessageHistory.storeMessageTimestamp(senderId, timestampMillis, messageText)
            EnvelopeManager.storeEnvelope(
                envelopeNum,
                EnvelopeInfo(
                    sender = senderId,  // Use bestId instead of requiring phone number
                    timestamp = timestampMillis,
                    preview = messageText.take(100),
                    isReactable = true,
                    destination = account,
                    isSentByBot = false,
                    account = account,
                    status = "DELIVERED" // Incoming message
                )
            )

            EventBus.broadcast("envelope", json.encodeToString(EnvelopeEvent(
                number = envelopeNum,
                sender = senderId,  // Use bestId
                preview = messageText.take(100),
                timestamp = timestampMillis,
                isSentByBot = false,
                destination = account,
                messageType = "message",
                account = account,
                canReact = true,
                status = "DELIVERED"
            )))

            processed

        } catch (e: Exception) {
            log("ERROR", "Error processing message envelope", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    /**
     * Processa sync sent message (mensagens enviadas por esta conta)
     */
    fun processSyncSentMessage(envelope: MessageEnvelope, account: String): ProcessedMessage? {
        return try {
            val sync = envelope.sync().unwrap() ?: return null
            val sent = sync.sent().unwrap() ?: return null
            
            val destination = sent.destination().unwrap()
            val destNumber = destination?.numberOrNull()
            val destUuid = destination?.uuidStringOrNull()
            val to = destination?.bestId() ?: ""
            
            log("DEBUG", "Processing sync sent", mapOf(
                "hasDestination" to (destination != null).toString(),
                "destNumber" to (destNumber ?: "null"),
                "to" to to
            ))
            
            // Sync pode ser com ou sem mensagem
            val message = sent.message().unwrap()
            val messageBody = message?.body()?.unwrap()
            
            // Se não tem corpo de mensagem, é só um sync (read receipt, typing, etc)
            if (messageBody == null) {
                val chatNumber = destNumber ?: to
                
                // Se não conseguimos identificar o chat, ignorar completamente
                if (chatNumber.isEmpty()) {
                    log("DEBUG", "🔄 Sync received without destination - ignoring", mapOf(
                        "timestamp" to sent.timestamp().toString()
                    ))
                    return null
                }
                
                log("INFO", "🔄 Sync event", mapOf(
                    "chat" to chatNumber,
                    "timestamp" to sent.timestamp().toString()
                ))
                
                // Adicionar ao buffer para API consumir
                SyncEventBuffer.addSync(chatNumber, sent.timestamp())
                
                return null  // Não criar envelope para sync puro
            }
            
            // Sync com mensagem real: criar envelope
            // Se não tiver destinatário, ignorar (ex: mensagem para si mesmo)
            if (to.isEmpty()) {
                log("DEBUG", "Sync message without destination - ignoring", mapOf(
                    "text" to messageBody.take(30)
                ))
                return null
            }
            
            // Adicionar sync ao buffer para a API
            SyncEventBuffer.addSync(to, sent.timestamp())
            
            val from = account
            val realTimestampMillis = sent.timestamp()
            val timestamp = Instant.ofEpochMilli(realTimestampMillis)
            val isCommand = messageBody.startsWith("/")

            // DEDUPLICATION LOGIC:
            // Check if we already have an envelope for this timestamp/destination (created by sendMessage)
            val existingEnvelope = EnvelopeManager.findBotEnvelopeNearTimestamp(realTimestampMillis, destNumber ?: to, account)
            
            if (existingEnvelope != null) {
                val (envNum, oldInfo) = existingEnvelope
                
                // Update existing envelope with precise timestamp if needed
                if (oldInfo.timestamp != realTimestampMillis) {
                    EnvelopeManager.updateEnvelope(envNum, oldInfo.copy(timestamp = realTimestampMillis))
                    log("DEBUG", "Updated envelope timestamp from sync", mapOf(
                        "envelope" to "#$envNum",
                        "old" to oldInfo.timestamp.toString(),
                        "new" to realTimestampMillis.toString()
                    ))
                } else {
                    log("DEBUG", "Duplicate sync sent message ignored", mapOf(
                        "envelope" to "#$envNum",
                        "timestamp" to realTimestampMillis.toString()
                    ))
                }
                
                // Already handled by sendMessage(), so don't log again or create new envelope
                return null
            }

            val processed = ProcessedMessage(
                from = from,
                fromNumber = account,
                fromUuid = null,
                to = to,
                toNumber = destNumber,
                text = messageBody,
                timestamp = timestamp,
                timestampMillis = realTimestampMillis,
                isCommand = isCommand,
                replyTo = to,
                isFromMe = true
            )
            
            // Log to terminal
            logSyncSentMessage(processed)
            
            // Store in message history for AI context
            MessageHistory.storeMessageTimestamp(destNumber ?: to, realTimestampMillis, messageBody)
            
            // Create envelope and broadcast for TUI
            // (Sent messages from other devices like signal-web need envelopes too!)
            val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
            EnvelopeManager.storeEnvelope(envelopeNum, EnvelopeInfo(
                sender = to, // Fix: For sent messages, sender = who we're chatting with (destination)
                timestamp = realTimestampMillis,
                preview = messageBody.take(100),
                isReactable = false,
                destination = to,
                isSentByBot = true,
                messageType = "sync_message",
                account = account,
                status = "SENT"
            ))
            
            // Store timestamp mapping for receipts
            MessageProcessor.storeMessageTimestamp(
                account, realTimestampMillis, messageBody, 
                envelopeNum, true, to, true
            )
            
            // Broadcast envelope event via SSE
            EventBus.broadcast("envelope", json.encodeToString(EnvelopeEvent(
                number = envelopeNum,
                sender = to, // Fix: For sent messages, sender = who we're chatting with (destination)
                preview = messageBody.take(100),
                timestamp = realTimestampMillis,
                isSentByBot = true,
                destination = to,
                messageType = "sync_message",
                account = account,
                canReact = false,
                status = "SENT"
            )))
            
            processed

        } catch (e: Exception) {
            log("ERROR", "Error processing sync sent message", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    /**
     * Processa indicador de digitação
     */
    fun processTypingIndicator(envelope: MessageEnvelope, account: String): String? {
        return try {
            val typing = envelope.typing().unwrap() ?: return null
            val typingType = typing.type()

            val sender = envelope.sourceAddress.unwrap() ?: return null
            val from = sender.bestId()
            val displayName = EnvelopeManager.getContactName(from, account) ?: "User"

            val typingIcon = when (typingType.toString()) {
                "STARTED" -> ""
                "STOPPED" -> ""
                else -> ""
            }
            
            val typingText = when (typingType.toString()) {
                "STARTED" -> "Digitando..."
                "STOPPED" -> "Parou de digitar"
                else -> "Typing $typingType"
            }

            val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
            
            VisualLogger.logEnvelope(
                envelopeNum = envelopeNum,
                direction = VisualLogger.Direction.INCOMING,
                account = account,
                senderName = displayName,
                senderId = from,
                receiverName = "Bot",
                receiverId = account,
                timestamp = envelope.timestamp(),
                content = "$typingIcon $typingText",
                eventType = VisualLogger.EventType.TYPING
            )
            
            // Return formatted string for compatibility or just empty if handled by logger
             "${TEAL}:::${RESET} ${BG_SURFACE2}${MAUVE}  $typingIcon   ${BG_MANTLE}${TEAL} 󰾞 ${RESET} ${BG_SURFACE1}${TEXT}$typingText${RESET}"

        } catch (e: Exception) {
            log("ERROR", "Error processing typing indicator", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    /**
     * Processa receipt (delivery/read)
     */
    fun processReceipt(envelope: MessageEnvelope): String? {
        return try {
            val receipt = envelope.receipt().unwrap() ?: return null
            val receiptType = receipt.type()
            val botNumber = EnvelopeManager.accountNumber ?: ""
            
            // Update envelope statuses via ReceiptHandler
            val updatedEnvelopeNum = ReceiptHandler.processReceipt(envelope, botNumber)
            
            // Keep existing logic for timestamp correction
            if (receipt.timestamps() != null && botNumber.isNotEmpty()) {
                receipt.timestamps().forEach { realTimestamp ->
                    val matchingEnvelope = EnvelopeManager.findBotEnvelopeNearTimestamp(realTimestamp)
                    
                    if (matchingEnvelope != null) {
                        val (envNum, oldInfo) = matchingEnvelope
                        EnvelopeManager.updateEnvelope(envNum, oldInfo.copy(timestamp = realTimestamp))
                        
                        log("INFO", "✅ Timestamp REAL capturado", mapOf(
                            "envelope" to "#$envNum",
                            "old" to oldInfo.timestamp.toString(),
                            "real" to realTimestamp.toString(),
                            "diff" to "${realTimestamp - oldInfo.timestamp}ms"
                        ))
                    }
                }
            }

            val sender = envelope.sourceAddress.unwrap() ?: return null
            val from = sender.bestId()
            val displayName = EnvelopeManager.getContactName(from) ?: "User"
            
            val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
            
            // Ref info
            val refInfo = if (updatedEnvelopeNum != null) "#$updatedEnvelopeNum" else "(msg desconhecida)"
            val eventType = if (receiptType.toString() == "READ" || receiptType.toString() == "VIEWED") 
                 VisualLogger.EventType.RECEIPT_READ 
            else 
                 VisualLogger.EventType.RECEIPT

            val receiptText = "Receipt: $receiptType"
            
            // Visual Log
            VisualLogger.logEnvelope(
                envelopeNum = envelopeNum,
                direction = VisualLogger.Direction.INCOMING,
                account = botNumber,
                senderName = displayName,
                senderId = from,
                receiverName = "Bot",
                receiverId = botNumber,
                timestamp = envelope.timestamp(),
                content = receiptText,
                eventType = eventType,
                refInfo = refInfo
            )

            // Store & Broadcast (Keep existing logic)
            MessageHistory.storeMessageTimestamp(from, envelope.timestamp(), "$receiptText $refInfo")
             EnvelopeManager.storeEnvelope(envelopeNum, EnvelopeInfo(
                sender = from,
                timestamp = envelope.timestamp(),
                preview = "$receiptText $refInfo",
                isReactable = false,
                destination = botNumber,
                isSentByBot = false,
                account = botNumber,
                status = "DELIVERED"
            ))
            
            EventBus.broadcast("envelope", json.encodeToString(EnvelopeEvent(
                number = envelopeNum,
                sender = from,
                preview = "$receiptText $refInfo",
                timestamp = envelope.timestamp(),
                isSentByBot = false,
                destination = botNumber,
                messageType = "receipt", 
                account = botNumber,
                canReact = false,
                status = "DELIVERED"
            )))
            
            MessageHistory.addDaemonLog("Envelope #$envelopeNum: Receipt $receiptType from $displayName")

            "Receipt: $receiptType from $from"

        } catch (e: Exception) {
            log("ERROR", "Error processing receipt", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    /**
     * Processa sync message (sync normal)
     */
    fun processSyncMessage(envelope: MessageEnvelope): ProcessedMessage? {
        return try {
            val sync = envelope.sync().unwrap() ?: return null
            
            // Detectar tipo de sync
            val syncType = when {
                sync.read().isNotEmpty() -> "read"
                sync.contacts().isPresent -> "contacts"
                sync.groups().isPresent -> "groups"
                sync.blocked().isPresent -> "blocked"
                sync.viewed().isNotEmpty() -> "viewed"
                sync.viewOnceOpen().isPresent -> "viewOnceOpen"
                sync.messageRequestResponse().isPresent -> "messageRequest"
                else -> "other"
            }
            
            log("INFO", "🔄 Sync event", mapOf(
                "type" to syncType,
                "timestamp" to System.currentTimeMillis().toString()
            ))
            
            // Adicionar ao buffer para API (não criar envelope visível)
            SyncEventBuffer.addSync("sync:$syncType", System.currentTimeMillis())
            
            // Retornar null para não criar mensagem visível no chat
            null

        } catch (e: Exception) {
            log("ERROR", "Error processing sync message", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    /**
     * Processa remote delete
     */
    fun processRemoteDelete(envelope: MessageEnvelope, account: String): String? {
        return try {
            val dataMessage = envelope.data()
            if (!dataMessage.isPresent) return null

            val remoteDeleteId = dataMessage.get().remoteDeleteId()
            if (!remoteDeleteId.isPresent) return null

            val deletedTimestamp = remoteDeleteId.get()
            
            val sender = envelope.sourceAddress.unwrap() ?: return null
            val from = sender.bestId()

            val deletedEnvelope = EnvelopeManager.findEnvelopeByTimestamp(from, deletedTimestamp, account)

            val targetInfo = if (deletedEnvelope != null) "#$deletedEnvelope" else "timestamp=$deletedTimestamp"
            val senderName = EnvelopeManager.getContactName(from, account) ?: "User"

            val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
            val deleteText = "[Remote Delete: $targetInfo]"
            
            VisualLogger.logEnvelope(
                envelopeNum = envelopeNum,
                direction = VisualLogger.Direction.INCOMING,
                account = account,
                senderName = senderName,
                senderId = from,
                receiverName = "Bot",
                receiverId = account,
                timestamp = envelope.timestamp(),
                content = "Apagou a mensagem $targetInfo",
                eventType = VisualLogger.EventType.DELETE
            )

            MessageHistory.storeMessageTimestamp(from, envelope.timestamp(), deleteText)
            EnvelopeManager.storeEnvelope(envelopeNum, EnvelopeInfo(
                sender = from,
                timestamp = envelope.timestamp(),
                preview = deleteText.take(50),
                isReactable = false,
                destination = account,
                isSentByBot = false,
                account = account,
                status = "DELIVERED"
            ))
            
            // Broadcast delete envelope via SSE
            EventBus.broadcast("envelope", json.encodeToString(EnvelopeEvent(
                number = envelopeNum,
                sender = from,
                preview = deleteText.take(100),
                timestamp = envelope.timestamp(),
                isSentByBot = false,
                destination = account,
                messageType = "delete",
                account = account,
                canReact = false,
                status = "DELIVERED"
            )))

            log("INFO", "🗑️ Mensagem apagada detectada", mapOf(
                "from" to from.take(12),
                "deletedTimestamp" to deletedTimestamp.toString(),
                "envelope" to (deletedEnvelope?.toString() ?: "unknown")
            ))

            "Remote delete: $deletedTimestamp"

        } catch (e: Exception) {
            log("ERROR", "Error processing remote delete", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    /**
     * Processa reação
     */
    fun processReaction(envelope: MessageEnvelope, account: String): String? {
        return try {
            val dataMessage = envelope.data()
            if (!dataMessage.isPresent) return null

            val reactionOptional = dataMessage.get().reaction()
            if (!reactionOptional.isPresent) return null

            val reaction = reactionOptional.get()
            val emoji = reaction.emoji()
            val targetTimestamp = reaction.targetSentTimestamp()
            val targetAuthor = reaction.targetAuthor()
            val isRemove = reaction.isRemove()

            val senderAddr = envelope.sourceAddress.unwrap() ?: return null
            val from = senderAddr.bestId()
            val isSentByBot = from == account

            val senderName = if (isSentByBot) "Você (Bot)" else (EnvelopeManager.getContactName(from) ?: "User")

            val targetAuthorNumber = targetAuthor.numberOrNull() ?: targetAuthor.uuidStringOrNull() ?: "unknown"
            val targetAuthorName = EnvelopeManager.getContactName(targetAuthorNumber) ?: "User"

            val targetEnvelope = EnvelopeManager.findEnvelopeByTimestamp(targetAuthorNumber, targetTimestamp, account)
            val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
            val reactionText = "[Reaction: ${if (isRemove) "remove" else "add"} $emoji to $targetAuthorName]"
            
            val dest = if (isSentByBot) targetAuthorNumber else account
            
            VisualLogger.logEnvelope(
                envelopeNum = envelopeNum,
                direction = if (isSentByBot) VisualLogger.Direction.OUTGOING else VisualLogger.Direction.INCOMING,
                account = account,
                senderName = senderName,
                senderId = from,
                receiverName = if (isSentByBot) targetAuthorName else "Bot",
                receiverId = dest,
                timestamp = envelope.timestamp(),
                content = "${if(isRemove) "removeu" else "reagiu com"} $emoji no envelope ${if(targetEnvelope != null) "#$targetEnvelope" else "msg"}",
                eventType = if (isRemove) VisualLogger.EventType.REACTION_REMOVE else VisualLogger.EventType.REACTION
            )

            MessageHistory.storeMessageTimestamp(
                if (isSentByBot) account else from,
                envelope.timestamp(),
                reactionText
            )
            EnvelopeManager.storeEnvelope(envelopeNum, EnvelopeInfo(
                sender = if (isSentByBot) dest else from, 
                timestamp = envelope.timestamp(),
                preview = reactionText.take(50),
                isReactable = false,
                destination = dest,
                isSentByBot = isSentByBot,
                account = account,
                status = if (isSentByBot) "SENT" else "DELIVERED"
            ))
            
            // Broadcast reaction envelope via SSE
            EventBus.broadcast("envelope", json.encodeToString(EnvelopeEvent(
                number = envelopeNum,
                sender = if (isSentByBot) dest else from,
                preview = reactionText.take(100),
                timestamp = envelope.timestamp(),
                isSentByBot = isSentByBot,
                destination = dest,
                messageType = "reaction",
                account = account,
                canReact = false,
                status = if (isSentByBot) "SENT" else "DELIVERED"
            )))

            "Reaction: $emoji from $from"

        } catch (e: Exception) {
            log("ERROR", "Error processing reaction", mapOf("error" to (e.message ?: "unknown")))
            null
        }
    }

    // === HELPERS PRIVADOS ===

    private fun logProcessedMessage(msg: ProcessedMessage): Long {
        val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
        val displayName = EnvelopeManager.getContactName(msg.from) ?: "User"
        
        VisualLogger.logEnvelope(
            envelopeNum = envelopeNum,
            direction = VisualLogger.Direction.INCOMING,
            account = msg.to,
            senderName = displayName,
            senderId = msg.from,
            receiverName = "Bot",
            receiverId = msg.to,
            timestamp = msg.timestampMillis,
            content = msg.text,
            eventType = if (msg.isCommand) VisualLogger.EventType.COMMAND else VisualLogger.EventType.MESSAGE
        )
        
        MessageHistory.addDaemonLog("Envelope #$envelopeNum: $displayName - ${msg.text.take(100)}")
        return envelopeNum
    }

    private fun logSyncSentMessage(msg: ProcessedMessage): Long {
        val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
        val recipientName = EnvelopeManager.getContactName(msg.to) ?: "User"

        VisualLogger.logEnvelope(
            envelopeNum = envelopeNum,
            direction = VisualLogger.Direction.OUTGOING,
            account = msg.from,
            senderName = "Você (Bot)",
            senderId = msg.from,
            receiverName = recipientName,
            receiverId = msg.to,
            timestamp = msg.timestampMillis,
            content = msg.text,
            eventType = if (msg.isCommand) VisualLogger.EventType.COMMAND else VisualLogger.EventType.MESSAGE
        )
        
        return envelopeNum
    }

    private fun formatCompleteEnvelope(envelope: MessageEnvelope): String {
        return try {
            // Skip creating envelopes for receipts - they're handled by ReceiptEvents
            if (envelope.receipt().isPresent) {
                return ""
            }
            
            val sender = envelope.sourceAddress.unwrap() ?: return ""
            val senderNumber = sender.numberOrNull()
            val senderUuid = sender.uuidStringOrNull()
            val from = sender.bestId()

            val time = Instant.ofEpochMilli(envelope.timestamp()).atZone(ZoneId.systemDefault()).format(timeFormatter)
            val uuid = senderUuid?.take(8) ?: senderNumber?.takeLast(4) ?: "unknown"
            val displayNumber = senderNumber ?: senderUuid?.take(12) ?: from

            val displayName = try {
                EnvelopeManager.getContactName(from) ?: senderNumber?.takeLast(4)?.let { "User-$it" } ?: "Unknown"
            } catch (e: Exception) {
                senderNumber?.takeLast(4)?.let { "User-$it" } ?: "Unknown"
            }
            
            val envelopeNum = EnvelopeManager.getNextEnvelopeNumber()
            
            val messagePreview = when {
                envelope.data().isPresent -> envelope.data().get().body().orElse("")
                envelope.typing().isPresent -> "[Typing indicator]"
                envelope.sync().isPresent -> "[Sync message]"
                else -> "[Unknown message type]"
            }
            
            MessageHistory.storeMessageTimestamp(from, envelope.timestamp(), messagePreview)
            EnvelopeManager.storeEnvelope(envelopeNum, EnvelopeInfo(
                sender = from,
                timestamp = envelope.timestamp(),
                preview = messagePreview.take(50),
                isReactable = false,
                destination = EnvelopeManager.accountNumber ?: "",
                isSentByBot = false,
                account = EnvelopeManager.accountNumber ?: "",
                status = "DELIVERED"
            ))

            buildString {
                appendLine("")
                appendLine("${TEAL}:::${RESET} ${BG_CRUST}${MAUVE}        ${RESET}${YELLOW}#${envelopeNum} ${BASE}$uuid${RESET}")
                appendLine("${TEAL}:::${RESET} ${BG_MANTLE}${SKY}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAROON} $displayName")
                appendLine("${TEAL}:::${RESET} ${BG_BASE}${TEAL}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAUVE} $displayNumber")
                appendLine("${TEAL}:::${RESET} ${BG_SURFACE1}${TEXT}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${PINK} $time")
            }
        } catch (e: Exception) {
            log("ERROR", "Error formatting envelope", mapOf("error" to (e.message ?: "unknown")))
            ""
        }
    }
}
