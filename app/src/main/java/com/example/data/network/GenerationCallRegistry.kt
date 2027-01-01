package com.example.data.network

import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry that groups in-flight OkHttp [Call] instances by Smart Search
 * `generationId`. Allows atomic per-generation detachment so asynchronous socket/stream
 * teardown cleanup on `Dispatchers.IO` cancels only obsolete generation `G` without ever
 * affecting an overlapping newer generation `G+1`.
 */
class GenerationCallRegistry {
    private val callsByGeneration = ConcurrentHashMap<Long, MutableSet<Call>>()
    private val cancelledGenerations = ConcurrentHashMap.newKeySet<Long>()

    /**
     * Registers [call] under [generationId].
     *
     * Returns `false` if [generationId] has already been cancelled via [detachGeneration];
     * callers should immediately tear down [call] on an I/O thread instead of executing it.
     */
    fun register(generationId: Long, call: Call): Boolean {
        if (generationId > 0L && generationId in cancelledGenerations) {
            return false
        }
        var accepted = false
        callsByGeneration.compute(generationId) { _, existing ->
            if (generationId > 0L && generationId in cancelledGenerations) {
                accepted = false
                existing
            } else {
                val bucket = existing ?: ConcurrentHashMap.newKeySet<Call>()
                bucket.add(call)
                accepted = true
                bucket
            }
        }
        return accepted
    }

    /**
     * Removes [call] from [generationId]'s bucket and deletes the bucket when empty.
     */
    fun unregister(generationId: Long, call: Call) {
        callsByGeneration.computeIfPresent(generationId) { _, bucket ->
            bucket.remove(call)
            if (bucket.isEmpty()) null else bucket
        }
    }

    /**
     * Atomically marks [generationId] as cancelled (when `> 0L`), removes its bucket from the
     * registry, and returns a snapshot of the detached calls for off-UI-thread teardown cleanup.
     */
    fun detachGeneration(generationId: Long): List<Call> {
        if (generationId > 0L) {
            cancelledGenerations.add(generationId)
        }
        val detached = mutableListOf<Call>()
        callsByGeneration.computeIfPresent(generationId) { _, bucket ->
            detached.addAll(bucket)
            bucket.clear()
            null
        }
        return detached
    }

    /**
     * Marks a generation as completely finished so neither empty buckets nor cancellation
     * markers accumulate over long sessions.
     */
    fun markGenerationFinished(generationId: Long) {
        if (generationId > 0L) {
            cancelledGenerations.remove(generationId)
        }
        callsByGeneration.computeIfPresent(generationId) { _, bucket ->
            if (bucket.isEmpty()) null else bucket
        }
    }

    /**
     * Atomically detaches all currently tracked calls across all generations (legacy fallback).
     */
    fun detachAll(): List<Call> {
        val detached = mutableListOf<Call>()
        val keys = callsByGeneration.keys.toList()
        for (key in keys) {
            if (key > 0L) cancelledGenerations.add(key)
            callsByGeneration.computeIfPresent(key) { _, bucket ->
                detached.addAll(bucket)
                bucket.clear()
                null
            }
        }
        return detached
    }

    internal fun trackedGenerationCount(): Int = callsByGeneration.size

    internal fun trackedCallCount(generationId: Long): Int =
        callsByGeneration[generationId]?.size ?: 0
}
