package signalbot.bot

import org.asamk.signal.manager.ProvisioningManager
import org.asamk.signal.manager.api.DeviceLinkUrl
import org.asamk.signal.manager.api.ServiceEnvironment
import org.asamk.signal.manager.api.TrustNewIdentity
import org.asamk.signal.manager.SignalAccountFiles
import org.asamk.signal.manager.Settings
import org.whispersystems.signalservice.api.util.DeviceNameUtil
import java.io.File
import java.net.URI
import java.nio.file.Paths

object DeviceManager {
    private var linkMode = false
    private var deviceId: String? = null
    private var masterDevice: String? = null
    private var associatedNumber: String? = null
    private val dataPath = Paths.get(System.getProperty("user.home"), ".local/share/signal-cli")

    data class AccountInfo(
        val number: String,
        val uuid: String,
        val path: String
    )

    /**
     * Setup link mode - creates provisioning manager and generates QR code
     */
    fun setupLinkMode(deviceName: String = "koog-bot"): Boolean {
        return try {
            log("INFO", "Creating device link", mapOf("device" to deviceName))

            // Initialize SignalAccountFiles
            val signalAccountFiles = SignalAccountFiles(
                File(dataPath.toString()),
                ServiceEnvironment.LIVE,
                "Signal-Android/7.57.1 koog-bot/1.0.0",  // userAgent
                Settings(TrustNewIdentity.ON_FIRST_USE, false)
            )

            // Create provisioning manager using signal-cli API
            val manager = signalAccountFiles.initProvisioningManager()

            // Generate device link URL
            val deviceLinkInfo = manager.getDeviceLinkUri()
            val linkUrl = deviceLinkInfo.toString()

            log("INFO", "Device link generated", mapOf("url_length" to linkUrl.length.toString()))

            // Display QR code
            println()
            println("=".repeat(60))
            println("DEVICE LINKING - SCAN QR CODE")
            println("=".repeat(60))
            println()

            generateQRCode(linkUrl)

            println()
            println("=".repeat(60))
            println("Open Signal -> Settings -> Linked Devices -> +")
            println("=".repeat(60))
            println()

            // Wait for linking to complete
            log("INFO", "Waiting for device linking...")
            println("${YELLOW}Waiting 30 seconds for you to scan the QR code...${RESET}")

            Thread.sleep(30000)

            // After linking attempt, finish provisioning
            try {
                // The actual linking happens through the QR code scan
                // finishDeviceLink returns the account number
                associatedNumber = manager.finishDeviceLink(deviceName)
                linkMode = true

                if (associatedNumber != null) {
                    log("INFO", "Device linked successfully!", mapOf("number" to associatedNumber!!))
                    println("${GREEN}✓ Device linked: $associatedNumber${RESET}")
                    return true
                } else {
                    log("WARN", "Linking timeout - association not detected")
                    println("${RED}⏰ Linking timeout${RESET}")
                    return false
                }
            } catch (e: Exception) {
                log("ERROR", "Error finishing device link", mapOf("error" to (e.message ?: "unknown")))
                return false
            }

        } catch (e: Exception) {
            log("ERROR", "Error in setupLinkMode", mapOf("error" to (e.message ?: "unknown")))
            e.printStackTrace()
            false
        }
    }

    /**
     * Generate and display QR code using qrencode
     */
    private fun generateQRCode(linkUri: String) {
        try {
            val process = ProcessBuilder("qrencode", "-t", "ANSIUTF8", "-m", "2", linkUri)
                .redirectErrorStream(true)
                .start()

            val reader = process.inputStream.bufferedReader()
            println("${BG_CRUST}${TEAL} 󰀻 ${RESET}".repeat(20))
            reader.useLines { lines ->
                lines.forEach { println(it) }
            }
            println("${BG_CRUST}${TEAL} 󰀻 ${RESET}".repeat(20))

            process.waitFor()
        } catch (e: Exception) {
            log("WARN", "Failed to generate QR code visual", mapOf("error" to (e.message ?: "unknown")))
            println("\n🔗 Link to copy manually:")
            println("   $linkUri")
        }
    }

    /**
     * List all configured accounts using MultiAccountManager
     */
    fun listConfiguredAccounts(): List<AccountInfo> {
        return try {
            val accountsFile = File(dataPath.toFile(), "data/accounts.json")
            if (!accountsFile.exists()) {
                log("WARN", "No accounts file found")
                return emptyList()
            }

            // Initialize SignalAccountFiles
            val signalAccountFiles = SignalAccountFiles(
                File(dataPath.toString()),
                ServiceEnvironment.LIVE,
                "Signal-Android/7.57.1 koog-bot/1.0.0",  // userAgent
                Settings(TrustNewIdentity.ON_FIRST_USE, false)
            )

            // Parse accounts using signal-cli's MultiAccountManager
            val manager = signalAccountFiles.initMultiAccountManager()
            val accounts = mutableListOf<AccountInfo>()

            // Get all account numbers
            manager.accountNumbers.forEach { number ->
                try {
                    val mgr = manager.getManager(number)
                    val uuid = mgr?.selfNumber ?: number  // Use selfNumber or fallback to number
                    accounts.add(AccountInfo(
                        number = number,
                        uuid = uuid,
                        path = dataPath.toString()
                    ))
                } catch (e: Exception) {
                    log("DEBUG", "Error getting account info", mapOf("number" to number))
                }
            }

            log("DEBUG", "Accounts found", mapOf("count" to accounts.size.toString()))
            accounts

        } catch (e: Exception) {
            log("ERROR", "Error listing accounts", mapOf("error" to (e.message ?: "unknown")))
            emptyList()
        }
    }

    /**
     * Interactive account selection
     */
    fun selectAccountInteractive(): String? {
        val accounts = listConfiguredAccounts()
        if (accounts.isEmpty()) {
            log("ERROR", "No configured accounts found")
            return null
        }

        if (accounts.size == 1) {
            log("INFO", "Only one account found", mapOf("account" to accounts.first().number))
            return accounts.first().number
        }

        println("\n${TEAL}Configured accounts:${RESET}")
        accounts.forEachIndexed { index, acc ->
            println("  ${GREEN}${index + 1}.${RESET} ${acc.number}")
        }

        print("\n${YELLOW}Choose account (1-${accounts.size}):${RESET} ")

        return try {
            val choice = readlnOrNull()?.trim()?.toIntOrNull()
            if (choice != null && choice >= 1 && choice <= accounts.size) {
                val selected = accounts[choice - 1].number
                log("INFO", "Account selected", mapOf("account" to selected))
                selected
            } else {
                log("WARN", "Invalid choice, using first account")
                accounts.first().number
            }
        } catch (e: Exception) {
            log("ERROR", "Error reading choice", mapOf("error" to (e.message ?: "unknown")))
            accounts.first().number
        }
    }

    fun isLinkMode(): Boolean = linkMode
    fun getDeviceId(): String? = deviceId
    fun getMasterDevice(): String? = masterDevice
    fun getAssociatedNumber(): String? = associatedNumber
}
