package com.example.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext

/**
 * Safe alternative to kotlin.runCatching for suspend functions.
 * Always rethrows [CancellationException] so structured concurrency is preserved.
 */
suspend inline fun <T> suspendRunCatching(crossinline block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (ce: CancellationException) {
    throw ce
} catch (t: Throwable) {
    Result.failure(t)
}

/**
 * Thread- and coroutine-scoped bucket that binds synchronous OkHttp [Call] instances to a
 * coroutine [Job] so cancelling the caller immediately invokes [Call.cancel] on in-flight sockets.
 */
class CancellableCallBucket {
    private val cancelled = AtomicBoolean(false)
    private val calls: MutableSet<Call> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))

    fun isCancelled(): Boolean = cancelled.get()

    fun register(call: Call): Boolean {
        if (cancelled.get()) {
            runCatching { call.cancel() }
            return false
        }
        calls.add(call)
        if (cancelled.get()) {
            calls.remove(call)
            runCatching { call.cancel() }
            return false
        }
        return true
    }

    fun unregister(call: Call) {
        calls.remove(call)
    }

    fun cancelAll() {
        if (!cancelled.compareAndSet(false, true)) return
        val snapshot = synchronized(calls) { calls.toList().also { calls.clear() } }
        snapshot.forEach { call -> runCatching { call.cancel() } }
    }
}

object ActiveCallScope {
    internal val threadBucket = ThreadLocal<CancellableCallBucket?>()

    fun current(): CancellableCallBucket? = threadBucket.get()

    fun <T> withBucket(bucket: CancellableCallBucket, block: () -> T): T {
        val previous = threadBucket.get()
        threadBucket.set(bucket)
        return try {
            block()
        } finally {
            threadBucket.set(previous)
        }
    }
}

/**
 * Propagates a [CancellableCallBucket] across coroutine suspensions and worker thread hops.
 */
class CallBucketContextElement(
    val bucket: CancellableCallBucket
) : ThreadContextElement<CancellableCallBucket?> {
    companion object Key : CoroutineContext.Key<CallBucketContextElement>

    override val key: CoroutineContext.Key<CallBucketContextElement>
        get() = Key

    override fun updateThreadContext(context: CoroutineContext): CancellableCallBucket? {
        val previous = ActiveCallScope.threadBucket.get()
        ActiveCallScope.threadBucket.set(bucket)
        return previous
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: CancellableCallBucket?) {
        ActiveCallScope.threadBucket.set(oldState)
    }
}

/**
 * Runs a suspending or blocking IO block bound to the calling coroutine's [Job].
 * Any OkHttp [Call] executed via [executeInScope] inside [block] (including across
 * child suspend calls and dispatcher hops) is cancelled IMMEDIATELY when the caller
 * invokes `job.cancel()`, even while blocked inside synchronous `Call.execute()`.
 */
suspend fun <T> withCancellableIo(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    block: suspend CoroutineScope.() -> T
): T {
    val callerJob = kotlin.coroutines.coroutineContext[Job]
    val existing = kotlin.coroutines.coroutineContext[CallBucketContextElement]?.bucket
    if (callerJob != null && !callerJob.isActive) {
        existing?.cancelAll()
        throw CancellationException("IO coroutine already cancelled")
    }
    if (existing != null) {
        return withContext(dispatcher, block)
    }

    val bucket = CancellableCallBucket()
    val finishedNormally = AtomicBoolean(false)
    return coroutineScope {
        val watcher = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!finishedNormally.get()) {
                    bucket.cancelAll()
                }
            }
        }
        try {
            val result = withContext(dispatcher + CallBucketContextElement(bucket), block)
            finishedNormally.set(true)
            result
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (bucket.isCancelled() || !isActive) {
                throw CancellationException("HTTP call cancelled").apply { initCause(e) }
            }
            throw e
        } finally {
            finishedNormally.set(true)
            watcher.cancel()
            bucket.cancelAll()
        }
    }
}

/**
 * Executes an OkHttp [Call] while registering it in the active [ActiveCallScope] bucket
 * if one exists, guaranteeing immediate socket cancellation on coroutine cancellation.
 */
fun <T> Call.executeInScope(block: (Response) -> T): T {
    val bucket = ActiveCallScope.current()
    if (bucket != null && !bucket.register(this)) {
        throw CancellationException("HTTP call cancelled before execution")
    }
    return try {
        execute().use(block)
    } finally {
        bucket?.unregister(this)
    }
}
