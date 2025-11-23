package signalbot.bot.events

import signalbot.bot.*
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Server-Sent Events (SSE) EventBus
 * Manages SSE clients and broadcasts events for real-time updates
 */
object EventBus {
    private val clients = CopyOnWriteArrayList<SSEClient>()
    private val nextId = AtomicLong(1)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val heartbeatExecutor = Executors.newSingleThreadScheduledExecutor()
    
    data class SSEClient(
        val exchange: HttpExchange,
        val subscribedAt: Long = System.currentTimeMillis(),
        val lock: Any = Any()  // Per-client write lock
    )
    
    init {
        // Start heartbeat to keep connections alive (every 15 seconds)
        heartbeatExecutor.scheduleAtFixedRate({
            // Send both ping event and SSE comment for maximum compatibility
            broadcast("ping", """{"timestamp":${System.currentTimeMillis()}}""")
            sendCommentToAll(": keepalive")
        }, 15, 15, TimeUnit.SECONDS)
        
        log("INFO", "EventBus initialized with heartbeat (15s)")
    }
    
    /**
     * Subscribe a new SSE client
     */
    fun subscribe(exchange: HttpExchange) {
        try {
            // Set SSE headers
            exchange.responseHeaders.apply {
                add("Content-Type", "text/event-stream")
                add("Cache-Control", "no-cache")
                add("Connection", "keep-alive")
                add("Access-Control-Allow-Origin", "http://127.0.0.1")
                add("X-Accel-Buffering", "no") // Disable nginx buffering
            }
            
            // Send response headers (chunked encoding, never close)
            exchange.sendResponseHeaders(200, 0)
            
            val client = SSEClient(exchange)
            clients.add(client)
            
            log("INFO", "SSE client subscribed", mapOf(
                "total_clients" to clients.size.toString(),
                "remote_addr" to exchange.remoteAddress.toString()
            ))
            
            // Send initial connection message
            val connectedMsg = """{"message":"Connected to Signal Bot events","timestamp":${System.currentTimeMillis()}}"""
            sendEvent(client, "connected", connectedMsg)
            
        } catch (e: Exception) {
            log("ERROR", "Failed to subscribe SSE client", mapOf("error" to (e.message ?: "unknown")))
            exchange.close()
        }
    }
    
    /**
     * Broadcast an event to all connected clients (use String for JSON payload)
     */
    fun broadcast(eventType: String, jsonPayload: String) {
        // Visual log for important events
        if (eventType == "envelope" || eventType == "typing" || eventType == "connected") {
            val icon = when(eventType) {
                "envelope" -> "📨"
                "typing" -> "💬"
                "connected" -> "🔌"
                else -> "📡"
            }
            println("${TEAL}:::${RESET} ${BG_SURFACE2}${MAUVE} $icon SSE ${RESET} ${BG_MANTLE}${TEAL} $eventType ${RESET} ${SUBTEXT1}${jsonPayload.take(60)}...${RESET}")
        }

        log("DEBUG", "Broadcasting SSE event", mapOf(
            "type" to eventType,
            "clients" to clients.size.toString(),
            "payload" to jsonPayload.take(100)
        ))
        
        if (clients.isEmpty()) return
        
        val id = nextId.getAndIncrement()
        val data = "id: $id\nevent: $eventType\ndata: $jsonPayload\n\n"
        val bytes = data.toByteArray(Charsets.UTF_8)
        
        // Send to all clients, remove failed ones
        clients.forEach { client ->
            try {
                synchronized(client.lock) {  // Serialize writes per client
                    client.exchange.responseBody.write(bytes)
                    client.exchange.responseBody.flush()
                }
            } catch (e: IOException) {
                log("DEBUG", "SSE client disconnected", mapOf(
                    "duration" to "${(System.currentTimeMillis() - client.subscribedAt) / 1000}s"
                ))
                clients.remove(client)
                try {
                    client.exchange.close()
                } catch (_: Exception) {}
            }
        }
    }
    
    /**
     * Send event to a specific client
     */
    private fun sendEvent(client: SSEClient, eventType: String, jsonPayload: String) {
        try {
            val id = nextId.getAndIncrement()
            val data = "id: $id\nevent: $eventType\ndata: $jsonPayload\n\n"
            val bytes = data.toByteArray(Charsets.UTF_8)
            
            synchronized(client.lock) {  // Serialize writes per client
                client.exchange.responseBody.write(bytes)
                client.exchange.responseBody.flush()
            }
        } catch (e: IOException) {
            clients.remove(client)
            try {
                client.exchange.close()
            } catch (_: Exception) {}
        }
    }
    
    /**
     * Send SSE comment to all clients (for keep-alive)
     */
    private fun sendCommentToAll(comment: String) {
        if (clients.isEmpty()) return
        
        val data = "$comment\n"
        val bytes = data.toByteArray(Charsets.UTF_8)
        
        clients.forEach { client ->
            try {
                synchronized(client.lock) {  // Serialize writes per client
                    client.exchange.responseBody.write(bytes)
                    client.exchange.responseBody.flush()
                }
            } catch (e: IOException) {
                clients.remove(client)
                try {
                    client.exchange.close()
                } catch (_: Exception) {}
            }
        }
    }
    
    /**
     * Get current number of connected clients
     */
    fun clientCount(): Int = clients.size
    
    /**
     * Shutdown the EventBus
     */
    fun shutdown() {
        heartbeatExecutor.shutdown()
        clients.forEach { 
            try { 
                it.exchange.close() 
            } catch (_: Exception) {} 
        }
        clients.clear()
        log("INFO", "EventBus shutdown")
    }
}

// Event payloads
@Serializable
data class EnvelopeEvent(
    val number: Long,
    val sender: String,
    val preview: String,
    val timestamp: Long,
    val isSentByBot: Boolean,
    val canReact: Boolean = false,
    val destination: String? = null,
    val messageType: String = "message",
    val account: String,
    val status: String = "SENT"
)

@Serializable
data class StatusEvent(
    val connected: Boolean,
    val account: String?,
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
data class TypingEvent(
    val sender: String,
    val isTyping: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val account: String
)

@Serializable
data class ReceiptEvent(
    val messageTimestamp: Long,
    val sender: String,
    val type: String, // "delivery", "read", "viewed"
    val timestamp: Long = System.currentTimeMillis(),
    val account: String
)

@Serializable
data class ResetEvent(
    val reason: String = "account_switch",
    val timestamp: Long = System.currentTimeMillis()
)
