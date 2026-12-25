package com.example.util

import kotlinx.coroutines.CancellationException

/**
 * Like [kotlin.runCatching], but always rethrows [CancellationException] so
 * structured coroutine cancellation is never accidentally swallowed.
 */
inline fun <T> runSuspendCatching(block: () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }
}
