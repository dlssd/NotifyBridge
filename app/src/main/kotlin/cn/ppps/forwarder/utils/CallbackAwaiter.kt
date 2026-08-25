package cn.ppps.forwarder.utils

import kotlinx.coroutines.suspendCancellableCoroutine

fun interface CancellationHandle {
    fun cancel()
}

/**
 * Bridges one callback result into a cancellable suspension without blocking a thread.
 */
internal suspend fun <T> awaitCallback(
    register: (callback: (Result<T>) -> Unit) -> CancellationHandle,
): T = suspendCancellableCoroutine { continuation ->
    try {
        val cancellationHandle = register { result ->
            if (continuation.isActive) continuation.resumeWith(result)
        }
        continuation.invokeOnCancellation { cancellationHandle.cancel() }
    } catch (throwable: Throwable) {
        if (continuation.isActive) continuation.resumeWith(Result.failure(throwable))
    }
}
