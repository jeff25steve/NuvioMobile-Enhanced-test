package com.nuvio.app.features.details

import io.ktor.http.Headers
import io.ktor.http.fromHttpToGmtDate
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.time.TimeSource

// Only anonymous public metadata GETs with explicit freshness. Never retain cookies,
// user-specific variants or an unrecognised freshness policy.
internal fun reuseMillis(headers: Headers, nowMs: Long, elapsedMs: Long): Long {
    if (headers["Set-Cookie"] != null || headers["Pragma"] != null) return 0
    if (headers.getAll("Vary").orEmpty().flatMap { it.split(',') }.any {
            it.trim().lowercase() !in setOf("accept", "accept-encoding", "user-agent")
        }) return 0
    val policy = headers.getAll("Cache-Control")?.joinToString(",") ?: return 0
    if ('"' in policy) return 0
    val directives = policy.lowercase().split(',').map { it.trim() }
    if (directives.any { it.substringBefore('=').trim() in setOf("private", "no-store", "no-cache") }) return 0
    val lifetime = directives.singleOrNull { it.startsWith("max-age=") }
        ?.substringAfter('=')?.toIntOrNull()?.takeIf { it > 0 } ?: return 0
    val age = headers["Age"]?.let { it.toIntOrNull()?.takeIf { seconds -> seconds >= 0 } ?: return 0 } ?: 0
    val apparentAge = headers["Date"]?.let {
        val sent = runCatching { it.fromHttpToGmtDate().timestamp }.getOrNull() ?: return 0
        nowMs - sent
    } ?: 0L
    return (lifetime * 1000L - maxOf(apparentAge, age * 1000L + elapsedMs)).coerceIn(0L, 300_000L)
}

private val start = TimeSource.Monotonic.markNow()

// Keep raw public responses separate from the final, user-specific details.
// Generation checks prevent a late response from refilling a cleared cache.
internal class PublicResponseCache(
    private val maxChars: Int = 1_048_576,
    private val now: () -> Long = { start.elapsedNow().inWholeMilliseconds },
) {
    private class Entry(val value: String, val expires: Long)
    private val lock = SynchronizedObject()
    // Keep an existing opaque metadata owner key, never a new account/credential field.
    private data class ExactOwnerScope(val key: Any) {
        override fun toString(): String = "ExactOwnerScope"
    }
    private var scopeIdentity: Any? = null
    private var generation = Any()
    private val entries = linkedMapOf<String, Entry>()
    private var size = 0

    fun scope(profileId: Int): Any = scopeIdentity(profileId)

    /** Exact owner admission and scope replacement are one short local transaction. */
    fun scope(owner: MetadataAccessOwner): Any? =
        owner.readIfCurrent { scopeIdentity(ExactOwnerScope(owner.key)) }

    private fun scopeIdentity(identity: Any): Any = synchronized(lock) {
        if (scopeIdentity != identity) {
            reset()
            scopeIdentity = identity
        }
        generation
    }

    fun clear() = synchronized(lock) { reset() }

    private fun reset() {
        scopeIdentity = null
        generation = Any()
        entries.clear()
        size = 0
    }

    fun get(scope: Any, key: String): String? = synchronized(lock) {
        if (scope !== generation) return@synchronized null
        val entry = entries.remove(key) ?: return@synchronized null
        if (entry.expires <= now()) {
            size -= key.length + entry.value.length
            return@synchronized null
        }
        entries[key] = entry
        entry.value
    }

    fun put(scope: Any, key: String, value: String, ttlMs: Long) = synchronized(lock) {
        val cost = key.length + value.length
        if (scope !== generation || ttlMs <= 0 || cost > maxChars || value.isBlank()) return@synchronized
        entries.remove(key)?.let { size -= key.length + it.value.length }
        while (entries.size >= 32 || size + cost > maxChars) {
            val oldest = entries.keys.first()
            size -= oldest.length + entries.remove(oldest)!!.value.length
        }
        entries[key] = Entry(value, now() + ttlMs)
        size += cost
    }
}
