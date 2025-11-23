package signalbot.utils

import org.asamk.signal.manager.Manager
import org.asamk.signal.manager.api.RecipientIdentifier

/**
 * Signal-CLI helper functions
 * Simplifies common Signal operations
 */

/** Get display name for a contact (name, or User-XXXX fallback) */
fun Manager.displayNameFor(identifier: String, accountNumber: String): String =
    runCatching {
        // Fix: Pass accountNumber instead of null for correct multi-account resolution
        getContactOrProfileName(RecipientIdentifier.Single.fromString(identifier, accountNumber))
            ?: identifier.takeLast(4).let { "User-$it" }
    }.getOrElse { identifier.takeLast(4).let { "User-$it" } }

/** Convert string (phone/UUID) to RecipientIdentifier */
fun String.toRecipientId(accountNumber: String): RecipientIdentifier.Single =
    // Fix: Pass accountNumber instead of null for correct multi-account resolution
    RecipientIdentifier.Single.fromString(this, accountNumber)
