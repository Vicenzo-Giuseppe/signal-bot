package signalbot.utils

/**
 * Simple burst rate limiter
 * Prevents too many operations in a short time window
 */
class BurstLimiter(
    private val maxBurst: Int,        // Max operations allowed
    private val resetWindowMs: Long    // Time window for reset
) {
    private var count = 0
    private var lastOperation = 0L

    /** 
     * Try to acquire permission for one operation
     * Returns false if burst limit exceeded
     */
    @Synchronized
    fun tryAcquire(): Boolean {
        val now = System.currentTimeMillis()
        
        // Reset counter if window expired
        if (now - lastOperation > resetWindowMs) {
            count = 0
        }
        
        lastOperation = now
        
        // Check if we're over the limit
        if (count >= maxBurst) {
            return false
        }
        
        count++
        return true
    }
    
    /** Calculate delay based on current burst count */
    fun suggestDelay(isSelfMessage: Boolean): Long {
        return if (isSelfMessage) {
            when {
                count == 1 -> 500L
                count <= 3 -> 3000L
                count <= 5 -> 5000L
                else -> 8000L
            }
        } else {
            when {
                count <= 4 -> 1000L
                count <= 8 -> 2000L
                else -> 3000L
            }
        }
    }
}
