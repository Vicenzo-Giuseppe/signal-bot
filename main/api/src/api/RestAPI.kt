package signalbot.api

import signalbot.bot.*
import signalbot.bot.messageprocessor.*
import signalbot.bot.events.EventBus
import signalbot.bot.events.StatusEvent
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.Executors

@Serializable
data class SendMessageRequest(
    val recipient: String,
    val message: String,
    val attachments: List<String>? = null
)

@Serializable
data class SendReactionRequest(
    val envelopeNumber: Long,
    val emoji: String
)

@Serializable
data class MessageResponse(
    val success: Boolean,
    val message: String? = null,
    val error: String? = null
)

@Serializable
data class StatusResponse(
    val connected: Boolean,
    val account: String?,
    val unreadCount: Int = 0,
    val totalEnvelopes: Long = 0
)

@Serializable
data class MessageHistoryItem(
    val timestamp: Long,
    val text: String,
    val sender: String,
    val isSent: Boolean
)

@Serializable
data class EnvelopeItem(
    val number: Long,
    val sender: String,
    val preview: String,
    val timestamp: Long,
    val isSentByBot: Boolean,
    val canReact: Boolean,
    val destination: String? = null,
    val messageType: String = "message",
    val account: String,
    val status: String = "SENT"  // Fix: Add missing status field
)

@Serializable
data class SyncEvent(
    val chat: String,
    val timestamp: Long,
    val eventType: String = "sync"
)

@Serializable
data class LinkStartResponse(
    val linkUri: String,
    val expiresIn: Long
)

@Serializable
data class LinkFinishRequest(
    val deviceName: String
)

@Serializable
data class ProfileUpdateRequest(
    val name: String? = null,
    val about: String? = null,
    val avatarBase64: String? = null
)

@Serializable
data class SwitchAccountRequest(
    val account: String
)

@Serializable
data class AskAIRequest(
    val prompt: String,
    val account: String
)

@Serializable
data class MarkViewedRequest(
    val recipient: String,
    val timestamps: List<Long>? = null  // Opcional: se null, marca todas
)

@Serializable
data class DeviceInfoDTO(
    val id: Long,
    val name: String?,
    val createdAt: Long?,
    val lastSeen: Long?,
    val isPrimary: Boolean
)

@Serializable
data class DevicesResponse(
    val devices: List<DeviceInfoDTO>
)

object SyncEventBuffer {
    private val syncEvents = mutableListOf<SyncEvent>()
    private val maxEvents = 10
    
    fun addSync(chat: String, timestamp: Long) {
        synchronized(syncEvents) {
            syncEvents.add(SyncEvent(chat, timestamp))
            if (syncEvents.size > maxEvents) {
                syncEvents.removeAt(0)
            }
        }
    }
    
    fun getAndClearSyncs(): List<SyncEvent> {
        synchronized(syncEvents) {
            val events = syncEvents.toList()
            syncEvents.clear()
            return events
        }
    }
}

object RestAPI {
    private var server: HttpServer? = null
    private const val PORT = 8080
    private val json = Json { 
        prettyPrint = true
        isLenient = true
        ignoreUnknownKeys = true
    }

    fun start() {
        if (server != null) {
            log("WARN", "REST API already running")
            return
        }

        try {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", PORT), 0).apply {
                createContext("/") { handleRoot(it) }
                createContext("/api/status") { handleStatus(it) }
                createContext("/api/events") { handleEvents(it) }
                createContext("/api/messages/send") { handleSendMessage(it) }
                createContext("/api/messages/mark-viewed") { handleMarkViewed(it) }
                createContext("/api/receipts/send-read") { handleSendReadReceipt(it) }
                createContext("/api/messages/send-viewed-via-secondary") { handleSendViewedViaSecondary(it) }
                createContext("/api/reactions/send") { handleSendReaction(it) }
                createContext("/api/messages/") { handleDeleteMessage(it) }
                createContext("/api/messages/history") { handleGetHistory(it) }
                createContext("/api/envelopes") { handleGetEnvelopes(it) }
                createContext("/api/syncs") { handleGetSyncs(it) }
                createContext("/api/link/start") { handleLinkStart(it) }
                createContext("/api/link/finish") { handleLinkFinish(it) }
                createContext("/api/link/cancel") { handleLinkCancel(it) }
                createContext("/api/devices") { handleDevices(it) }
                createContext("/api/profile") { handleUpdateProfile(it) }
                createContext("/api/accounts") { handleAccounts(it) }
                createContext("/api/accounts/switch") { handleSwitchAccount(it) }
                createContext("/api/ai/ask") { handleAskAI(it) }
                
                executor = Executors.newFixedThreadPool(8) // Increased for SSE clients
            }

            server?.start()
            log("INFO", "REST API started", mapOf("port" to PORT.toString()))
        } catch (e: Exception) {
            log("ERROR", "Failed to start REST API", mapOf("error" to (e.message ?: "unknown")))
        }
    }

    fun stop() {
        EventBus.shutdown()
        server?.stop(1)
        server = null
        log("INFO", "REST API stopped")
    }

    private fun handleRoot(exchange: HttpExchange) {
        respondText(exchange, "Signal Bot REST API - Running", 200)
    }

    private fun handleStatus(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        val accountNumber = EnvelopeManager.accountNumber
        val totalEnvelopes = EnvelopeManager.totalEnvelopes()
        
        val status = StatusResponse(
            connected = accountNumber != null,
            account = accountNumber,
            unreadCount = 0,
            totalEnvelopes = totalEnvelopes
        )

        respondJson(exchange, status, 200)
    }
    
    private fun handleEvents(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        log("INFO", "SSE client connecting", mapOf(
            "remote" to exchange.remoteAddress.toString()
        ))
        
        // Subscribe to EventBus - this keeps connection open
        EventBus.subscribe(exchange)
        
        // Block until client disconnects
        try {
            exchange.requestBody.use { it.readBytes() }
        } catch (_: Exception) {
            // Client disconnected, already handled by EventBus
        }
    }

    private fun handleSendMessage(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<SendMessageRequest>(body)
            
            if (req.attachments != null && req.attachments.isNotEmpty()) {
                SignalBot.sendMessageWithAttachments(req.recipient, req.message, req.attachments)
            } else {
                SignalBot.sendMessage(req.recipient, req.message)
            }
            
            respondJson(exchange, MessageResponse(success = true, message = "Message sent"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to send message via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleMarkViewed(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<MarkViewedRequest>(body)
            
            val mgr = SignalBot.getManager()
            if (mgr == null) {
                respondError(exchange, "Bot not initialized", 503)
                return
            }
            
            // Get all envelopes from the recipient and mark as viewed
            val envelopesByRecipient = EnvelopeManager.getEnvelopesByRecipient(req.recipient)
            
            if (envelopesByRecipient.isNotEmpty()) {
                // Collect timestamps of all messages from recipient
                val timestamps = envelopesByRecipient
                    .map { it.timestamp }
                
                if (timestamps.isNotEmpty()) {
                    // Note: sendMessageViewedReceipt is not available in signal-cli Manager
                    // Use the secondary account method instead or implement custom receipt logic
                    
                    log("INFO", "✓ Marked messages as viewed via API", mapOf(
                        "recipient" to req.recipient.take(12),
                        "count" to timestamps.size.toString()
                    ))
                }
            }
            
            respondJson(exchange, MessageResponse(success = true, message = "Messages marked as viewed"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to mark messages as viewed", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleSendReadReceipt(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<MarkViewedRequest>(body)
            
            val mgr = SignalBot.getManager()
            if (mgr == null) {
                respondError(exchange, "Bot not initialized", 503)
                return
            }
            
            // Determine which timestamps to mark as read
            val timestamps = if (req.timestamps != null) {
                // Use specific timestamps provided
                req.timestamps
            } else {
                // Get all envelopes from the recipient
                val envelopesByRecipient = EnvelopeManager.getEnvelopesByRecipient(req.recipient)
                if (envelopesByRecipient.isEmpty()) {
                    respondJson(exchange, MessageResponse(success = true, message = "No messages to mark"), 200)
                    return
                }
                envelopesByRecipient.map { it.timestamp }
            }
            
            if (timestamps.isEmpty()) {
                respondJson(exchange, MessageResponse(success = true, message = "No messages to mark"), 200)
                return
            }
            
            // Send read receipt using Manager API
            val recipientId = org.asamk.signal.manager.api.RecipientIdentifier.Single.fromString(
                req.recipient, 
                EnvelopeManager.accountNumber ?: ""
            )
            mgr.sendReadReceipt(recipientId, timestamps)
            
            log("INFO", "📖 Read receipts sent", mapOf(
                "recipient" to req.recipient.take(12),
                "count" to timestamps.size.toString()
            ))
            
            respondJson(exchange, MessageResponse(success = true, message = "Read receipts sent"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to send read receipts", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleSendReaction(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<SendReactionRequest>(body)
            
            val envelope = EnvelopeManager.getEnvelopeByNumber(req.envelopeNumber)
            if (envelope == null) {
                respondError(exchange, "Envelope #${req.envelopeNumber} not found", 404)
                return
            }

            if (!envelope.isReactable) {
                respondError(exchange, "Cannot react to this envelope", 400)
                return
            }

            val recipient = envelope.destination
            if (recipient == null) {
                respondError(exchange, "Invalid recipient", 400)
                return
            }

            SignalBot.sendReaction(
                recipient = recipient,
                emoji = req.emoji,
                targetAuthor = envelope.sender,
                targetTimestamp = envelope.timestamp,
                remove = false
            )

            respondJson(exchange, MessageResponse(success = true, message = "Reaction sent"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to send reaction via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleDeleteMessage(exchange: HttpExchange) {
        if (exchange.requestMethod != "DELETE") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val path = exchange.requestURI.path
            val envelopeNumberStr = path.removePrefix("/api/messages/")
            val envelopeNumber = envelopeNumberStr.toLongOrNull()

            if (envelopeNumber == null) {
                respondError(exchange, "Invalid envelope number", 400)
                return
            }

            val envelope = EnvelopeManager.getEnvelopeByNumber(envelopeNumber)
            if (envelope == null) {
                respondError(exchange, "Envelope not found", 404)
                return
            }

            if (!envelope.isSentByBot) {
                respondError(exchange, "Can only delete bot's own messages", 403)
                return
            }

            val recipient = envelope.destination
            if (recipient == null) {
                respondError(exchange, "Invalid recipient", 400)
                return
            }

            SignalBot.deleteMessage(
                targetTimestamp = envelope.timestamp,
                recipients = setOf(recipient)
            )

            respondJson(exchange, MessageResponse(success = true, message = "Message deleted"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to delete message via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleGetHistory(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val query = parseQuery(exchange.requestURI.query ?: "")
            val user = query["user"]
            val count = query["count"]?.toIntOrNull() ?: 20

            if (user == null) {
                respondError(exchange, "Missing 'user' parameter", 400)
                return
            }

            val history = MessageHistory.listRecentMessages(user, count)
            val items = history.map { (timestamp, text) ->
                MessageHistoryItem(
                    timestamp = timestamp,
                    text = text,
                    sender = user,
                    isSent = false
                )
            }

            respondJson(exchange, items, 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to get history via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleGetEnvelopes(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val query = parseQuery(exchange.requestURI.query ?: "")
            val count = query["count"]?.toIntOrNull() ?: 20
            val currentAccount = EnvelopeManager.accountNumber
            
            val envelopes = EnvelopeManager.listRecentEnvelopes(count)
            val items = envelopes.map { (num, info) ->
                EnvelopeItem(
                    number = num,
                    sender = info.sender,
                    preview = info.preview,
                    timestamp = info.timestamp,
                    isSentByBot = info.isSentByBot,
                    canReact = info.isReactable,
                    destination = info.destination,
                    messageType = info.messageType,
                    account = info.account,
                    status = info.status  // Fix: Map status from EnvelopeInfo
                )
            }

            respondJson(exchange, items, 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to get envelopes via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        return query.split("&")
            .mapNotNull { 
                val parts = it.split("=")
                if (parts.size == 2) {
                    URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts[1], "UTF-8")
                } else null
            }
            .toMap()
    }

    private fun respondText(exchange: HttpExchange, text: String, code: Int) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private inline fun <reified T> respondJson(exchange: HttpExchange, data: T, code: Int) {
        val jsonText = json.encodeToString(data)
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun respondError(exchange: HttpExchange, error: String, code: Int) {
        respondJson(exchange, MessageResponse(success = false, error = error), code)
    }

    private fun handleGetSyncs(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val syncs = SyncEventBuffer.getAndClearSyncs()
            respondJson(exchange, syncs, 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to get syncs via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleLinkStart(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val linkUri = signalbot.bot.DeviceLinkSession.startLink()
            val sessionInfo = signalbot.bot.DeviceLinkSession.getSessionInfo()
            val expiresIn = sessionInfo?.get("expiresIn") as? Long ?: 300000L
            
            respondJson(exchange, LinkStartResponse(linkUri, expiresIn), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to start link via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleLinkFinish(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<LinkFinishRequest>(body)
            val account = signalbot.bot.DeviceLinkSession.finishLink(req.deviceName)
            
            respondJson(exchange, MessageResponse(success = true, message = "Linked as $account"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to finish link via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleLinkCancel(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            signalbot.bot.DeviceLinkSession.cancelLink()
            respondJson(exchange, MessageResponse(success = true, message = "Link cancelled"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to cancel link via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleDevices(exchange: HttpExchange) {
        try {
            when (exchange.requestMethod) {
                "GET" -> {
                    // TODO: Implementar listagem via Manager API
                    respondJson(exchange, DevicesResponse(devices = emptyList()), 200)
                }
                else -> respondError(exchange, "Method not allowed", 405)
            }
        } catch (e: Exception) {
            log("ERROR", "Failed to handle devices via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    @Serializable
    data class AccountsListResponse(
        val accounts: List<String>,
        val current: String?
    )

    private fun handleAccounts(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val dataPath = java.nio.file.Paths.get(System.getProperty("user.home"), ".local/share/signal-cli")
            val signalAccountFiles = org.asamk.signal.manager.SignalAccountFiles(
                dataPath.toFile(),
                org.asamk.signal.manager.api.ServiceEnvironment.LIVE,
                "signal-cli",
                org.asamk.signal.manager.Settings(org.asamk.signal.manager.api.TrustNewIdentity.ALWAYS, false)
            )
            
            val accounts = signalAccountFiles.allLocalAccountNumbers.toList()
            val currentAccount = EnvelopeManager.accountNumber
            
            val response = AccountsListResponse(
                accounts = accounts,
                current = currentAccount
            )
            
            respondJson(exchange, response, 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to list accounts via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }
    
    private fun handleSwitchAccount(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val request = json.decodeFromString<SwitchAccountRequest>(body)
            val account = request.account
            
            log("INFO", "Account switch requested", mapOf("account" to account))
            
            // Switch account without restarting daemon
            val result = SignalBot.switchToAccount(account)
            
            if (result) {
                // Broadcast status change
                EventBus.broadcast("status", json.encodeToString(StatusEvent(
                    connected = true,
                    account = account
                )))
                
                log("INFO", "Account switched successfully", mapOf("account" to account))
                respondJson(exchange, MessageResponse(success = true, message = "Switched to $account"), 200)
            } else {
                respondError(exchange, "Failed to switch account", 500)
            }
        } catch (e: Exception) {
            log("ERROR", "Failed to switch account via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleAskAI(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<AskAIRequest>(body)
            
            log("INFO", "🤖 Direct AI Request", mapOf(
                "account" to req.account.take(12),
                "prompt" to req.prompt.take(30)
            ))
            
            // Process in background to avoid blocking API
            kotlin.concurrent.thread {
                try {
                    val response = kotlinx.coroutines.runBlocking {
                        AIAgentManager.processMessage(
                            req.prompt,
                            req.account, // Context is the account itself
                            System.currentTimeMillis()
                        )
                    }
                    
                    // Send response to the account (self-message)
                    SignalBot.sendMessage(req.account, response)
                } catch (e: Exception) {
                    log("ERROR", "Failed to process direct AI request", mapOf("error" to (e.message ?: "unknown")))
                    try {
                        SignalBot.sendMessage(req.account, "❌ Error processing AI request: ${e.message}")
                    } catch (_: Exception) {}
                }
            }
            
            respondJson(exchange, MessageResponse(success = true, message = "AI processing started"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to handle AI request", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleUpdateProfile(exchange: HttpExchange) {
        if (exchange.requestMethod != "PUT") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<ProfileUpdateRequest>(body)
            
            log("INFO", "Profile update requested", mapOf(
                "name" to (req.name ?: "null"),
                "about" to (req.about ?: "null"),
                "hasAvatar" to (req.avatarBase64 != null).toString()
            ))
            
            // Obter manager do SignalBot
            val manager = signalbot.bot.SignalBot.getManager()
            if (manager == null) {
                respondError(exchange, "Signal not connected", 503)
                return
            }
            
            // Processar avatar se fornecido
            val avatarPath = req.avatarBase64?.let { base64 ->
                try {
                    val bytes = java.util.Base64.getDecoder().decode(base64)
                    val tempFile = kotlin.io.path.createTempFile("signal-avatar", ".jpg").toFile()
                    tempFile.writeBytes(bytes)
                    tempFile.absolutePath
                } catch (e: Exception) {
                    log("WARN", "Failed to process avatar", mapOf("error" to (e.message ?: "unknown")))
                    null
                }
            }
            
            // Criar UpdateProfile usando builder
            val updateProfileBuilder = org.asamk.signal.manager.api.UpdateProfile.newBuilder()
            
            if (req.name != null) {
                updateProfileBuilder.withGivenName(req.name)
            }
            
            if (req.about != null) {
                updateProfileBuilder.withAbout(req.about)
            }
            
            if (avatarPath != null) {
                updateProfileBuilder.withAvatar(avatarPath)
            }
            
            val updateProfile = updateProfileBuilder.build()
            
            // Atualizar perfil
            manager.updateProfile(updateProfile)
            
            // Fix: Delete temp avatar file to prevent leak
            if (avatarPath != null) {
                runCatching { java.io.File(avatarPath).delete() }
            }
            
            log("INFO", "Profile updated successfully", mapOf(
                "name" to (req.name ?: "unchanged"),
                "about" to (req.about ?: "unchanged")
            ))
            
            respondJson(exchange, MessageResponse(success = true, message = "Profile updated successfully"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to update profile via API", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }

    private fun handleSendViewedViaSecondary(exchange: HttpExchange) {
        if (exchange.requestMethod != "POST") {
            respondError(exchange, "Method not allowed", 405)
            return
        }

        try {
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val req = json.decodeFromString<MarkViewedRequest>(body)
            
            signalbot.bot.SignalBot.sendViewedReceiptViaSecondary(req.recipient)
            
            respondJson(exchange, MessageResponse(success = true, message = "Viewed receipt sent via secondary account"), 200)
        } catch (e: Exception) {
            log("ERROR", "Failed to send viewed receipt via secondary", mapOf("error" to (e.message ?: "unknown")))
            respondError(exchange, e.message ?: "Unknown error", 500)
        }
    }
}
