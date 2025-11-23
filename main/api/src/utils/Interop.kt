package signalbot.utils

import org.asamk.signal.manager.api.RecipientAddress
import java.util.Optional

/**
 * Signal API interop utilities
 * Simplifies working with Java Optional and signal-cli native types
 */

/** Safely unwrap Java Optional to Kotlin nullable */
fun <T> Optional<T>?.unwrap(): T? = this?.orElse(null)

/** Get phone number from RecipientAddress or null */
fun RecipientAddress.numberOrNull(): String? = number.unwrap()

/** Get UUID as string from RecipientAddress or null */
fun RecipientAddress.uuidStringOrNull(): String? = uuid().unwrap()?.toString()

/** Get best identifier (number, UUID, or fallback) */
fun RecipientAddress.bestId(): String = 
    numberOrNull() ?: uuidStringOrNull() ?: identifier
