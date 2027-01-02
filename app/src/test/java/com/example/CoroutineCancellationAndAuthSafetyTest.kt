package com.example

import com.example.core.suspendRunCatching
import com.example.core.executeInScope
import com.example.core.withCancellableIo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
class CoroutineCancellationAndAuthSafetyTest {

    @Test
    fun suspendRunCatching_rethrowsCancellationException() = runBlocking {
        var caughtCancel = false
        try {
            suspendRunCatching {
                throw CancellationException("job stopped")
            }
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue("suspendRunCatching must rethrow CancellationException", caughtCancel)
    }

    @Test
    fun suspendRunCatching_capturesRegularException() = runBlocking {
        val result = suspendRunCatching {
            throw IOException("network drop")
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun withCancellableIo_cancelsActiveOkHttpCallOnJobCancel() = runBlocking {
        val enteredExecute = CountDownLatch(1)
        val cancelledFlag = AtomicBoolean(false)
        val releaseExecute = CountDownLatch(1)

        val fakeCall = object : Call {
            private val req = Request.Builder().url("https://example.com/test").build()
            override fun request(): Request = req
            override fun execute(): Response {
                enteredExecute.countDown()
                releaseExecute.await(5, TimeUnit.SECONDS)
                if (cancelledFlag.get()) {
                    throw IOException("Canceled")
                }
                return Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody())
                    .build()
            }
            override fun enqueue(responseCallback: Callback) = Unit
            override fun cancel() {
                cancelledFlag.set(true)
                releaseExecute.countDown()
            }
            override fun isExecuted(): Boolean = true
            override fun isCanceled(): Boolean = cancelledFlag.get()
            override fun timeout(): Timeout = Timeout.NONE
            override fun clone(): Call = this
        }

        val completedWithCancel = CompletableDeferred<Boolean>()
        val job = launch(Dispatchers.Default) {
            try {
                withCancellableIo(Dispatchers.IO) {
                    fakeCall.executeInScope { it.body?.string().orEmpty() }
                }
                completedWithCancel.complete(false)
            } catch (_: CancellationException) {
                completedWithCancel.complete(true)
            }
        }

        assertTrue("Call should have entered execute()", enteredExecute.await(2, TimeUnit.SECONDS))
        job.cancel()
        assertTrue("Cancelling job must invoke Call.cancel()", cancelledFlag.get())
        assertTrue("Cancelled IO call must propagate CancellationException", completedWithCancel.await())
    }

    @Test
    fun withCancellableIo_propagatesBucketAcrossNestedSuspendCalls() = runBlocking {
        val cancelledFlag = AtomicBoolean(false)
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)

        val fakeCall = object : Call {
            private val req = Request.Builder().url("https://example.com/nested").build()
            override fun request(): Request = req
            override fun execute(): Response {
                started.countDown()
                gate.await(5, TimeUnit.SECONDS)
                throw IOException("Canceled")
            }
            override fun enqueue(responseCallback: Callback) = Unit
            override fun cancel() {
                cancelledFlag.set(true)
                gate.countDown()
            }
            override fun isExecuted(): Boolean = true
            override fun isCanceled(): Boolean = cancelledFlag.get()
            override fun timeout(): Timeout = Timeout.NONE
            override fun clone(): Call = this
        }

        suspend fun innerCall() = withCancellableIo(Dispatchers.IO) {
            fakeCall.executeInScope { it.code }
        }

        var propagated = false
        val job = launch(Dispatchers.Default) {
            try {
                withCancellableIo(Dispatchers.IO) {
                    innerCall()
                }
            } catch (_: CancellationException) {
                propagated = true
            }
        }

        assertTrue(started.await(2, TimeUnit.SECONDS))
        job.cancel()
        job.join()
        assertTrue("Nested withCancellableIo must still cancel OkHttp Call", cancelledFlag.get())
        assertTrue("Nested cancellation must surface as CancellationException", propagated)
    }

    @Test
    fun withCancellableIo_alreadyCancelledJobNeverExecutesBlock() = runBlocking {
        var executed = false
        val job = launch(Dispatchers.Default) {
            kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.cancel()
            try {
                withCancellableIo(Dispatchers.IO) {
                    executed = true
                }
            } catch (_: CancellationException) {
                // expected
            }
        }
        job.join()
        assertEquals(false, executed)
    }
}
