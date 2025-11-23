package signalbot.bot

import signalbot.utils.displayNameFor
import signalbot.utils.toRecipientId
import signalbot.bot.messageprocessor.EnvelopeManager
// Removed MessageProcessor import as it's in signalbot.bot
import signalbot.bot.events.EventBus
import signalbot.bot.events.StatusEvent
import signalbot.bot.events.TypingEvent
import signalbot.bot.events.ReceiptEvent
import signalbot.bot.events.EnvelopeEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.asamk.signal.manager.Manager
import org.asamk.signal.manager.SignalAccountFiles
import org.asamk.signal.manager.Settings
import org.asamk.signal.manager.api.Message
import org.asamk.signal.manager.api.MessageEnvelope
import org.asamk.signal.manager.api.ServiceEnvironment
import org.asamk.signal.manager.api.TrustNewIdentity
import org.asamk.signal.manager.storage.SignalAccount
import java.nio.file.Paths
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Optional
import kotlin.concurrent.thread

/**
 * Wrapper around signal-cli Manager to handle low-level Signal operations.
 * Separates signal-cli dependencies from the main bot logic.
 */
class SignalClient {
    private val dataPath = Paths.get(System.getProperty("user.home"), ".local/share/signal-cli")
    private val managers = mutableMapOf<String, Manager>()
    private val accountNumbers = mutableListOf<String>()
    private var currentManager: Manager? = null
    private var currentAccount: String? = null
    private var isRunning = true
    private val json = Json { ignoreUnknownKeys = true }
    
    // Rate limiting for reactions
    private val reactionLimiter = signalbot.utils.BurstLimiter(maxBurst = 20, resetWindowMs = 30_000)

    fun initialize(): Boolean {
        try {
            val signalAccountFiles = SignalAccountFiles(
                dataPath.toFile(),
                ServiceEnvironment.LIVE,
                "signal-cli",
                Settings(TrustNewIdentity.ALWAYS, false)
            )
            
            val accounts = signalAccountFiles.allLocalAccountNumbers
            if (accounts.isEmpty()) {
                log("WARN", "No Signal accounts found")
                return false
            }
            
            for (account in accounts) {
                managers[account] = signalAccountFiles.initManager(account)
                accountNumbers.add(account)
                log("INFO", "Account initialized", mapOf("account" to account))
            }
            
            if (accountNumbers.isNotEmpty()) {
                // Check for preferred account
                val preferredAccount = System.getProperty("signal.account")
                val target = preferredAccount?.takeIf { it in accountNumbers } ?: accountNumbers.first()
                
                switchToAccount(target)
            }
            
            return true
        } catch (e: Exception) {
            log("ERROR", "Error initializing SignalClient", mapOf("error" to (e.message ?: "unknown")))
            throw e
        }
    }

    fun switchToAccount(account: String): Boolean {
        if (!managers.containsKey(account)) return false
        
        currentAccount = account
        currentManager = managers[account]
        
        // Update global state helpers (legacy support)
        EnvelopeManager.accountNumber = account
        EnvelopeManager.manager = currentManager
        MessageProcessor.setAccountNumber(account)
        MessageProcessor.setManager(currentManager!!)
        
        EventBus.broadcast("status", json.encodeToString(StatusEvent(
            connected = true,
            account = account
        )))
        
        log("INFO", "Switched to account", mapOf("account" to account.take(12)))
        return true
    }

    fun getManager(): Manager? = currentManager
    fun getCurrentAccount(): String? = currentAccount
    fun getAccountNumbers(): List<String> = accountNumbers.toList()
    fun getManagerForAccount(account: String): Manager? = managers[account]

    fun sendMessage(recipient: String, message: String, attachmentPaths: List<String> = emptyList()) {
        val mgr = currentManager ?: throw Exception("Manager not initialized")
        val account = currentAccount ?: throw Exception("No account selected")
        
        val recipientId = recipient.toRecipientId(account)
        val messageObj = Message(
            message, 
            attachmentPaths, 
            false, 
            emptyList(), 
            Optional.empty(), 
            Optional.empty(), 
            emptyList(), 
            Optional.empty(), 
            emptyList()
        )

        val result = mgr.sendMessage(messageObj, setOf(recipientId), false)
        
        // Log and Store
        val envelopeNum = MessageProcessor.getNextEnvelopeNumberPublic()
        
        if (!DeviceManager.isLinkMode()) {
            val processed = signalbot.bot.ProcessedMessage(
                from = account,
                fromNumber = account,
                fromUuid = null,
                to = recipient,
                toNumber = recipient,
                text = message + if (attachmentPaths.isNotEmpty()) " [${attachmentPaths.size} attachment(s)]" else "",
                timestamp = Instant.ofEpochMilli(result.timestamp),
                timestampMillis = result.timestamp,
                isCommand = message.startsWith("/"),
                isFromMe = true
            )
            
            logImmediateSentMessage(processed, envelopeNum)
            
            MessageProcessor.storeMessageTimestamp(
                account, result.timestamp, message, 
                envelopeNum, true, recipient, true
            )
        }

        log("INFO", "Message sent", mapOf("to" to recipient.take(12)))
        
        EventBus.broadcast("envelope", json.encodeToString(EnvelopeEvent(
            number = envelopeNum,
            sender = account,
            preview = message.take(100) + if (attachmentPaths.isNotEmpty()) " 📎" else "",
            timestamp = result.timestamp,
            isSentByBot = true,
            destination = recipient,
            messageType = "message",
            account = account,
            canReact = false,
            status = "SENT"
        )))
    }

    fun sendReaction(recipient: String, emoji: String, targetAuthor: String, targetTimestamp: Long, remove: Boolean) {
        val mgr = currentManager ?: throw Exception("Manager not initialized")
        val account = currentAccount ?: throw Exception("No account selected")

        if (!reactionLimiter.tryAcquire()) {
            log("WARN", "Rate limited reaction", mapOf("recipient" to recipient))
            return
        }

        val isSelfMessage = targetAuthor == account
        Thread.sleep(reactionLimiter.suggestDelay(isSelfMessage))

        val recipientId = recipient.toRecipientId(account)
        val targetAuthorId = targetAuthor.toRecipientId(account)

        val result = mgr.sendMessageReaction(
            emoji, remove, targetAuthorId, targetTimestamp, 
            setOf(recipientId), false
        )
        
        logSentReaction(emoji, remove, recipient, targetAuthor, targetTimestamp, result.timestamp)
    }

    fun deleteMessage(targetTimestamp: Long, recipients: Set<String>) {
        val mgr = currentManager ?: throw Exception("Manager not initialized")
        val account = currentAccount ?: throw Exception("No account selected")
        
        val recipientIds = recipients.map { it.toRecipientId(account) }.toSet()
        mgr.sendRemoteDeleteMessage(targetTimestamp, recipientIds)
        
        log("INFO", "Message deleted", mapOf("timestamp" to targetTimestamp.toString()))
    }

    fun startReceivers(messageHandler: (MessageEnvelope, String, Manager) -> Unit) {
        managers.forEach { (account, mgr) ->
            thread(name = "Receiver-$account") {
                log("INFO", "Starting receiver", mapOf("account" to account.take(12)))
                while (isRunning) {
                    try {
                        mgr.receiveMessages(
                            Optional.of(Duration.ofSeconds(5)),
                            Optional.empty(),
                            object : Manager.ReceiveMessageHandler {
                                override fun handleMessage(envelope: MessageEnvelope, exception: Throwable?) {
                                    if (exception != null) {
                                        log("ERROR", "Receiver error", mapOf("account" to account, "error" to exception.message.toString()))
                                    } else {
                                        messageHandler(envelope, account, mgr)
                                    }
                                }
                            }
                        )
                        Thread.sleep(500)
                    } catch (e: Exception) {
                        if (isRunning) {
                            log("ERROR", "Receiver loop error", mapOf("error" to (e.message ?: "unknown")))
                            Thread.sleep(5000)
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        isRunning = false
    }

    // --- Private Helpers (Moved from SignalBot.kt) ---

    private fun logImmediateSentMessage(msg: signalbot.bot.ProcessedMessage, envelopeNum: Long) {
        val icon = if (msg.isCommand) "󰬌" else "󰵅"
        val color = if (msg.isCommand) PEACH else TEAL
        val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
        val time = msg.timestamp.atZone(ZoneId.systemDefault()).format(timeFormatter)
        
        // Get display name for recipient
        val recipientName = currentManager?.displayNameFor(msg.to, currentAccount ?: "")
            ?: msg.toNumber?.takeLast(4)?.let { "User-$it" } 
            ?: "Unknown"

        println()
        println("${TEAL}:::${RESET} ${BG_CRUST}${MAUVE}        ${RESET}${YELLOW}#${envelopeNum}${RESET}")
        println("${TEAL}:::${RESET} ${BG_MANTLE}${SKY}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${MAROON} Você (Bot)")
        println("${TEAL}:::${RESET} ${BG_BASE}${RED}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${SKY} $recipientName")
        println("${TEAL}:::${RESET} ${BG_SURFACE1}${TEXT}     ${BG_MANTLE}${TEAL} 󰾞 ${RESET}${PINK} $time")
        println("${TEAL}:::${RESET} ${BG_SURFACE2}${color}  $icon   ${BG_MANTLE}${TEAL} 󰾞 ${RESET} ${BG_SURFACE1}${RED}${msg.text.take(150)}${RESET}")
    }

    private fun logSentReaction(emoji: String, remove: Boolean, recipient: String, targetAuthor: String, targetTimestamp: Long, reactionTimestamp: Long) {
        val envelopeNum = MessageProcessor.getNextEnvelopeNumberPublic()
        val targetEnvelopeNum = EnvelopeManager.findEnvelopeByTimestamp(targetAuthor, targetTimestamp, currentAccount ?: "")
        val targetInfo = if (targetEnvelopeNum != null) "#$targetEnvelopeNum" else "msg"
        
        val recipientName = currentManager?.displayNameFor(recipient, currentAccount ?: "") ?: recipient
        val action = if (remove) "removeu" else "reagiu com"
        
        signalbot.bot.messageprocessor.VisualLogger.logEnvelope(
            envelopeNum = envelopeNum,
            direction = signalbot.bot.messageprocessor.VisualLogger.Direction.OUTGOING,
            account = currentAccount ?: "",
            senderName = "Você (Bot)",
            senderId = currentAccount ?: "",
            receiverName = recipientName,
            receiverId = recipient,
            timestamp = reactionTimestamp,
            content = "Bot $action $emoji no $targetInfo",
            eventType = if (remove) signalbot.bot.messageprocessor.VisualLogger.EventType.REACTION_REMOVE else signalbot.bot.messageprocessor.VisualLogger.EventType.REACTION
        )
        
        val reactionText = "[Reaction OUT: ${if (remove) "remove" else "add"} $emoji to $targetAuthor]"
        MessageProcessor.storeMessageTimestamp(currentAccount ?: "", reactionTimestamp, reactionText, envelopeNum, false, recipient, true)
    }
}
