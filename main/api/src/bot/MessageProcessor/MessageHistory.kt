package signalbot.bot.messageprocessor

/**
 * Gerencia histórico de mensagens por usuário
 */
object MessageHistory {
    private val messageTimestamps = mutableMapOf<String, MutableList<Pair<Long, String>>>()
    private val daemonLogs = mutableListOf<String>()
    
    private const val MAX_STORED_MESSAGES = 50
    private const val MAX_LOGS = 50

    /**
     * Armazena timestamp de mensagem no histórico do usuário
     */
    fun storeMessageTimestamp(senderNumber: String, timestamp: Long, messagePreview: String) {
        val list = messageTimestamps.getOrPut(senderNumber) { mutableListOf() }
        list.add(timestamp to messagePreview.take(50))
        if (list.size > MAX_STORED_MESSAGES) {
            list.removeAt(0)
        }
    }

    /**
     * Obtém timestamp da última mensagem de um usuário
     */
    fun getLastMessageTimestamp(senderNumber: String): Long? {
        return messageTimestamps[senderNumber]?.lastOrNull()?.first
    }

    /**
     * Obtém timestamp da N-ésima última mensagem (0 = última, 1 = penúltima, etc)
     */
    fun getMessageTimestamp(senderNumber: String, index: Int = 0): Long? {
        val list = messageTimestamps[senderNumber] ?: return null
        if (list.isEmpty() || index >= list.size) return null
        return list[list.size - 1 - index].first
    }

    /**
     * Lista últimas N mensagens de um usuário com timestamps
     */
    fun listRecentMessages(senderNumber: String, count: Int = 10): List<Pair<Long, String>> {
        return messageTimestamps[senderNumber]?.takeLast(count) ?: emptyList()
    }

    /**
     * Adiciona log do daemon ao buffer
     */
    fun addDaemonLog(log: String) {
        daemonLogs.add("[${java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))}] $log")
        if (daemonLogs.size > MAX_LOGS) {
            daemonLogs.removeAt(0)
        }
    }

    /**
     * Obtém últimos logs do daemon para contexto da IA
     */
    fun getRecentDaemonLogs(limit: Int = 20): String {
        return daemonLogs.takeLast(limit).joinToString("\n")
    }

    /**
     * Limpa os logs antigos
     */
    fun clearDaemonLogs() {
        daemonLogs.clear()
    }
}
