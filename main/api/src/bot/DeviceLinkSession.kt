package signalbot.bot

import org.asamk.signal.manager.ProvisioningManager
import org.asamk.signal.manager.api.ServiceEnvironment
import org.asamk.signal.manager.api.TrustNewIdentity
import org.asamk.signal.manager.SignalAccountFiles
import org.asamk.signal.manager.Settings
import java.io.File
import java.nio.file.Paths

/**
 * Gerencia sessão de linking de dispositivo
 * Mantém ProvisioningManager ativo entre start e finish
 */
object DeviceLinkSession {
    private var provisioning: ProvisioningManager? = null
    private var linkUri: String? = null
    private var sessionTimestamp: Long = 0
    private const val SESSION_TIMEOUT_MS = 5 * 60 * 1000 // 5 minutos

    /**
     * Inicia uma nova sessão de linking e retorna o link URI para QR code
     */
    @Synchronized
    fun startLink(dataPath: String = "/home/vicenzo/.local/share/signal-cli"): String {
        // Verificar se já existe sessão ativa válida
        if (provisioning != null && !isSessionExpired()) {
            return linkUri ?: throw IllegalStateException("Session corrupted")
        }
        
        try {
            // Usa mesma API do DeviceManager
            val signalAccountFiles = SignalAccountFiles(
                File(dataPath),
                ServiceEnvironment.LIVE,
                "Signal-Android/7.57.1 signal-tui/1.0.0",
                Settings(TrustNewIdentity.ON_FIRST_USE, false)
            )
            
            val pm = signalAccountFiles.initProvisioningManager()
            val uri = pm.getDeviceLinkUri().toString()
            
            provisioning = pm
            linkUri = uri
            sessionTimestamp = System.currentTimeMillis()
            
            log("INFO", "Device link session started", mapOf(
                "linkUri" to uri.take(50) + "...",
                "timestamp" to sessionTimestamp.toString()
            ))
            
            return uri
        } catch (e: Exception) {
            log("ERROR", "Failed to start device link", mapOf(
                "error" to (e.message ?: "unknown")
            ))
            throw e
        }
    }

    /**
     * Finaliza o linking com o device name fornecido
     * Retorna o número da conta linkada
     */
    @Synchronized
    fun finishLink(deviceName: String): String {
        val pm = provisioning ?: throw IllegalStateException("No active provisioning session")
        
        if (isSessionExpired()) {
            clearSession()
            throw IllegalStateException("Session expired. Please start a new link.")
        }
        
        try {
            val finalName = deviceName.ifBlank { "signal-tui-device" }
            
            log("INFO", "Finishing device link", mapOf(
                "deviceName" to finalName
            ))
            
            val account = pm.finishDeviceLink(finalName)
            
            log("INFO", "Device linked successfully", mapOf(
                "account" to account
            ))
            
            clearSession()
            return account
            
        } catch (e: Exception) {
            val errorMsg = e.message ?: "unknown"
            val stackTrace = e.stackTraceToString().take(500)
            log("ERROR", "Failed to finish device link", mapOf(
                "error" to errorMsg,
                "type" to e.javaClass.simpleName,
                "stack" to stackTrace
            ))
            clearSession()
            throw Exception("Failed to complete device linking: $errorMsg", e)
        }
    }

    /**
     * Cancela a sessão atual
     */
    @Synchronized
    fun cancelLink() {
        log("INFO", "Device link session cancelled")
        clearSession()
    }

    private fun isSessionExpired(): Boolean {
        return System.currentTimeMillis() - sessionTimestamp > SESSION_TIMEOUT_MS
    }

    private fun clearSession() {
        provisioning = null
        linkUri = null
        sessionTimestamp = 0
    }

    /**
     * Retorna informações sobre a sessão atual
     */
    @Synchronized
    fun getSessionInfo(): Map<String, Any>? {
        if (provisioning == null) return null
        
        return mapOf(
            "active" to true,
            "linkUri" to (linkUri ?: ""),
            "timestamp" to sessionTimestamp,
            "expiresIn" to (SESSION_TIMEOUT_MS - (System.currentTimeMillis() - sessionTimestamp))
        )
    }
}
