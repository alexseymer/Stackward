package dev.stackward.crypto

/**
 * Walks [error] and its cause chain (depth- and cycle-limited). True when [isMatch] accepts
 * the throwable itself or any cause.
 */
internal fun causeChainMatches(
    error: Throwable,
    isMatch: (Throwable) -> Boolean,
    maxDepth: Int = 32,
): Boolean {
    val seen = HashSet<Throwable>()
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < maxDepth) {
        if (!seen.add(current)) return false
        if (isMatch(current)) return true
        current = current.cause
        depth++
    }
    return false
}

/**
 * Maps a Keystore signing rejection onto [KeyLockedException] with the default message.
 * [isUserNotAuthenticated] is injectable so unit tests never touch Android Keystore classes.
 */
internal fun keyLockedIfKeystoreRejected(
    error: Throwable,
    isUserNotAuthenticated: (Throwable) -> Boolean,
    maxDepth: Int = 32,
): KeyLockedException? {
    if (error is KeyLockedException) return error
    if (!causeChainMatches(error, isUserNotAuthenticated, maxDepth)) return null
    return KeyLockedException(cause = error)
}
