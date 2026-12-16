package com.watube.yard.extensions

// region Common Utilities
/**
 * Runs [block], a step that may fail without consequence (closing a socket, deleting a temporary
 * file). Like [runCatching], whose result has to be used.
 */
inline fun <T> ignoreErrors(block: () -> T) {
    val _ = runCatching(block)
}
// endregion
