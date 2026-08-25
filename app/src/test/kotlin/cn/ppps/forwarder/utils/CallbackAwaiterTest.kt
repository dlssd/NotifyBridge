package cn.ppps.forwarder.utils

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CallbackAwaiterTest {

    @Test
    fun suspensionDoesNotCompleteBeforeCallback() = runBlocking {
        val callbackReady = CompletableDeferred<(Result<String>) -> Unit>()
        val result = async {
            awaitCallback { callback ->
                callbackReady.complete(callback)
                CancellationHandle {}
            }
        }

        val callback = callbackReady.await()
        assertFalse(result.isCompleted)
        callback(Result.success("sent"))

        assertEquals("sent", result.await())
    }

    @Test
    fun cancellationInvokesRegisteredHandle() = runBlocking {
        val registered = CompletableDeferred<Unit>()
        val cancelled = AtomicBoolean(false)
        val result = launch {
            awaitCallback<Unit> {
                registered.complete(Unit)
                CancellationHandle { cancelled.set(true) }
            }
        }

        registered.await()
        result.cancelAndJoin()

        assertTrue(cancelled.get())
    }

    @Test
    fun timeoutCancelsPendingCallback() = runBlocking {
        val cancelled = AtomicBoolean(false)
        try {
            withTimeout(100L) {
                awaitCallback<String> {
                    CancellationHandle { cancelled.set(true) }
                }
            }
            fail("Expected timeout")
        } catch (_: TimeoutCancellationException) {
            // Expected.
        }

        assertTrue(cancelled.get())
    }
}
