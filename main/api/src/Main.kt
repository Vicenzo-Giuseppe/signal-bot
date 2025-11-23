package signalbot

import signalbot.bot.*
import signalbot.api.RestAPI
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.nio.file.Paths
import java.security.Security

fun main(args: Array<String>) {
    try {
        println()
        
        // Initialize BouncyCastle provider (required for Signal crypto)
        Security.addProvider(BouncyCastleProvider())
        
        // Setup data directory
        val dataPath = Paths.get(System.getProperty("user.home"), ".local/share/signal-cli")
        File(dataPath.toString()).mkdirs()

        // Check environment variables
        val shouldLink = System.getenv("LINK")?.toBoolean() ?: false
        val deviceName = System.getenv("DEVICE_NAME") ?: "koog-agent"
        val enableRestAPI = System.getenv("REST_API")?.toBoolean() ?: true

        when {
            shouldLink -> {
                // Device linking
                println("Iniciando processo de linking...")
                println("Nome do dispositivo: $deviceName")
                println()

                if (DeviceManager.setupLinkMode(deviceName)) {
                    log("INFO", "Device linked successfully!")
                } else {
                    log("ERROR", "Device linking failed")
                }
            }
            else -> {
                // Start bot - will automatically detect and load all registered accounts
                log("INFO", "Starting Koog with all registered accounts", mapOf(
                    "restAPI" to enableRestAPI.toString()
                ))
                
                // Start REST API if enabled
                if (enableRestAPI) {
                    RestAPI.start()
                }
                
                // Start bot with all accounts
                SignalBot.mainWithAllAccounts(arrayOf())
            }
        }
    } catch (e: Exception) {
        println("\nErro: ${e.message}")
        e.printStackTrace()
    }
}

