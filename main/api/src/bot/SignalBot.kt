package signalbot.bot

import signalbot.bot.events.*
import signalbot.bot.messageprocessor.*
import signalbot.utils.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.asamk.signal.manager.Manager
import org.asamk.signal.manager.api.MessageEnvelope
import org.bouncycastle.jce.provider.BouncyCastleProvider
import kotlin.system.exitProcess
import java.time.Instant
import java.security.Security

/**
 * Signal Bot - High-level controller.
 * Orchestrates SignalClient, AIAgent, and MessageProcessing.
 */
object SignalBot {
    private val signalClient = SignalClient()
    private val json = Json { ignoreUnknownKeys = true }
    
    // Public accessors for API
    fun getManager(): Manager? = signalClient.getManager()
    fun getManagerForAccount(account: String): Manager? = signalClient.getManagerForAccount(account)
    fun getAllManagers(): Map<String, Manager> {
        val managers = mutableMapOf<String, Manager>()
        signalClient.getAccountNumbers().forEach { acc ->
            val mgr = signalClient.getManagerForAccount(acc)
            if (mgr != null) {
                managers[acc] = mgr
            }
        }
        return managers
    }
    
    fun switchToAccount(account: String): Boolean {
        return signalClient.switchToAccount(account)
    }

    fun sendMessage(recipient: String, message: String) {
        signalClient.sendMessage(recipient, message)
    }

    fun sendMessageWithAttachments(recipient: String, message: String, attachmentPaths: List<String>) {
        signalClient.sendMessage(recipient, message, attachmentPaths)
    }

    fun sendReaction(recipient: String, emoji: String, targetAuthor: String, targetTimestamp: Long, remove: Boolean) {
        signalClient.sendReaction(recipient, emoji, targetAuthor, targetTimestamp, remove)
    }

    fun deleteMessage(targetTimestamp: Long, recipients: Set<String>) {
        signalClient.deleteMessage(targetTimestamp, recipients)
    }

    /**
     * Main entry point
     */
    @JvmStatic
    fun main(args: Array<String>) {
        mainWithAllAccounts(args)
    }

    @JvmStatic
    fun mainWithAllAccounts(args: Array<String>) {
        Security.addProvider(BouncyCastleProvider())
        
        try {
            log("INFO", "Starting Signal-Bot...")
            
            // Initialize Signal Client
            if (signalClient.initialize()) {
                // Accounts found
                
                // Setup authorization
                Auth.setAuthorizedNumbers(signalClient.getAccountNumbers())
                
                // Initialize AI
                val apiKey = ""
                val aiConfig = AIAgentConfig(apiKey = apiKey)
                
                AIAgentManager.initialize(
                    config = aiConfig,
                    sendMessage = { r, m -> signalClient.sendMessage(r, m) },
                    sendReaction = { r, e, ta, tt, rm -> signalClient.sendReaction(r, e, ta, tt, rm) },
                    deleteMessage = { tt, rs -> signalClient.deleteMessage(tt, rs) },
                    manager = signalClient.getManager()
                )
                
                // Start processing messages
                signalClient.startReceivers { envelope, account, mgr ->
                    handleMultiAccountMessage(envelope, account, mgr)
                }
                
                // Wait indefinitely
                while (true) {
                    Thread.sleep(1000)
                }
            } else {
                // No accounts - Link Mode
                log("INFO", "Running in LINK-ONLY mode")
                EventBus.broadcast("status", json.encodeToString(StatusEvent(false, null)))
                
                while (true) {
                    Thread.sleep(1000)
                }
            }
            
        } catch (e: Exception) {
            log("ERROR", "Fatal error", mapOf("error" to (e.message ?: "unknown")))
            e.printStackTrace()
            exitProcess(1)
        }
    }

    // --- Logic handlers (Delegated to MessageProcessor) ---

    private fun handleMultiAccountMessage(envelope: MessageEnvelope, currentAccount: String, currentMgr: Manager) {
        try {
            // 1. Typing
            if (envelope.typing().isPresent) {
                val typingMessage = MessageProcessor.processTypingIndicator(envelope, currentAccount)
                if (typingMessage != null) {
                    val typing = envelope.typing().get()
                    val sender = envelope.sourceAddress.unwrap()?.bestId() ?: return
                    EventBus.broadcast("typing", json.encodeToString(TypingEvent(
                        sender = sender,
                        isTyping = typing.type().toString() == "STARTED",
                        account = currentAccount
                    )))
                }
                return
            }

            // 2. Receipts
            if (envelope.receipt().isPresent) {
                val receiptMessage = MessageProcessor.processReceipt(envelope, currentAccount)
                return
            }

            // 3. Sync Messages (Sent from other devices)
            if (envelope.sync().isPresent) {
                val sync = envelope.sync().get()
                if (sync.sent().isPresent) {
                    val processed = MessageProcessor.processSyncSentMessage(envelope, currentAccount)
                    if (processed != null) {
                        // Check for AI trigger on own messages sent from phone
                        if (processed.text.startsWith(":") && Auth.isAuthorized(processed.from)) {
                            handleAIMessage(processed)
                        } else if (processed.isCommand && Auth.isAuthorized(processed.from)) {
                            CommandProcessor.handleCommand(processed, { r, m -> sendMessage(r, m) }, { stop() })
                        }
                    }
                } else {
                    MessageProcessor.processSyncMessage(envelope, currentAccount)
                }
                return
            }

            // 4. Data Messages (Standard incoming)
            if (envelope.data().isPresent) {
                val data = envelope.data().get()
                
                // Reactions
                if (data.reaction().isPresent) {
                    MessageProcessor.processReaction(envelope, currentAccount)
                    return
                }
                
                // Remote Delete
                if (data.remoteDeleteId().isPresent) {
                    MessageProcessor.processRemoteDelete(envelope, currentAccount)
                    return
                }
            }

            // 5. Regular Message Processing
            val processed = MessageProcessor.processMessageEnvelope(envelope, currentAccount)
            if (processed != null) {
                // Auto delivery receipt
                sendAutomaticDeliveryReceipt(processed.from, processed.timestampMillis, currentAccount)
                
                // AI Trigger
                if (processed.text.startsWith(":") && Auth.isAuthorized(processed.from)) {
                    handleAIMessage(processed)
                    return
                }

                // Commands
                if (processed.isCommand) {
                    if (Auth.isAuthorized(processed.from)) {
                        CommandProcessor.handleCommand(processed, { r, m -> sendMessage(r, m) }, { stop() })
                    } else {
                        log("WARN", "Unauthorized command", mapOf("from" to processed.from))
                    }
                }
            }

        } catch (e: Exception) {
            log("ERROR", "Error processing message", mapOf("error" to (e.message ?: "unknown")))
            e.printStackTrace()
        }
    }

    private fun handleAIMessage(processed: ProcessedMessage) {
        // Running in background to not block receiver
        kotlin.concurrent.thread {
            try {
                log("INFO", "🤖 AI Request: ${processed.text.take(30)}")
                val response = kotlinx.coroutines.runBlocking {
                    AIAgentManager.processMessage(
                        processed.text,
                        processed.from,
                        processed.timestampMillis
                    )
                }
                
                // Reply to the source
                val replyTo = processed.replyTo ?: processed.from
                if (replyTo.isNotEmpty()) {
                    sendMessage(replyTo, response)
                }
            } catch (e: Exception) {
                log("ERROR", "AI processing failed", mapOf("error" to (e.message ?: "unknown")))
            }
        }
    }

    private fun sendAutomaticDeliveryReceipt(sender: String, timestamp: Long, account: String) {
        // We just broadcast to TUI that it's delivered (since we received it)
        // Actual signal delivery receipt is handled by signal-cli automatically usually
        EventBus.broadcast("receipt", json.encodeToString(ReceiptEvent(
            messageTimestamp = timestamp,
            sender = sender,
            type = "delivery",
            timestamp = System.currentTimeMillis(),
            account = account
        )))
    }
    
    fun sendViewedReceiptViaSecondary(recipient: String) {
        // Implementation delegated to helpers or kept simple
        log("WARN", "sendViewedReceiptViaSecondary not fully implemented in refactor")
    }

    fun stop() {
        signalClient.stop()
        exitProcess(0)
    }
}
