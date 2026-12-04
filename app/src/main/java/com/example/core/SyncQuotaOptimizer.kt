package com.example.core

import com.example.data.model.SvtTimestamp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Minimal header fetched during phase-1 delta synchronization so unchanged
 * rows (including heavy base64 images or large QCM JSON payloads) are never
 * re-downloaded from Supabase Postgrest.
 */
@Serializable
data class RowVersionHeader(
    @SerialName("id") val id: String = "",
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("is_read") val isRead: Boolean? = null
) {
    fun versionToken(): String {
        val parts = ArrayList<String>(3)
        normalizeTimestamp(updatedAt)?.let { parts.add("u:$it") }
        normalizeTimestamp(createdAt)?.let { parts.add("c:$it") }
        if (isRead != null) parts.add("r:$isRead")
        return parts.joinToString("|")
    }

    companion object {
        fun normalizeTimestamp(raw: String?): String? {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return null
            val parsed = SvtTimestamp.parseOrNull(clean) ?: return clean
            return fromSvtTimestamp(parsed)
        }

        fun fromSvtTimestamp(ts: SvtTimestamp?): String? {
            if (ts == null) return null
            val millis = (ts.nanoseconds / 1_000_000).coerceIn(0, 999)
            return "${ts.seconds}.$millis"
        }

        fun buildItemToken(
            updatedAt: SvtTimestamp? = null,
            createdAt: SvtTimestamp? = null,
            isRead: Boolean? = null
        ): String {
            val parts = ArrayList<String>(3)
            fromSvtTimestamp(updatedAt)?.let { parts.add("u:$it") }
            fromSvtTimestamp(createdAt)?.let { parts.add("c:$it") }
            if (isRead != null) parts.add("r:$isRead")
            return parts.joinToString("|")
        }
    }
}

data class DeltaSyncPlan(
    val idsToFetch: List<String>,
    val deletedIds: Set<String>
) {
    val hasRemoteChanges: Boolean
        get() = idsToFetch.isNotEmpty() || deletedIds.isNotEmpty()
}

object DeltaSyncPlanner {
    fun plan(
        cachedVersions: Map<String, String>,
        remoteHeaders: List<RowVersionHeader>
    ): DeltaSyncPlan {
        val remoteById = LinkedHashMap<String, String>(remoteHeaders.size)
        val idsToFetch = ArrayList<String>()
        for (header in remoteHeaders) {
            val id = header.id.trim()
            if (id.isEmpty()) continue
            val token = header.versionToken()
            remoteById[id] = token
            val cachedToken = cachedVersions[id]
            if (cachedToken == null || token.isEmpty() || cachedToken != token) {
                idsToFetch.add(id)
            }
        }
        val deletedIds = cachedVersions.keys.filterTo(LinkedHashSet()) { it !in remoteById }
        return DeltaSyncPlan(
            idsToFetch = idsToFetch,
            deletedIds = deletedIds
        )
    }

    fun <T> mergeDelta(
        cachedItems: List<T>,
        fetchedItems: List<T>,
        deletedIds: Set<String>,
        idSelector: (T) -> String
    ): List<T> {
        val merged = LinkedHashMap<String, T>(cachedItems.size + fetchedItems.size)
        for (item in cachedItems) {
            val id = idSelector(item)
            if (id.isNotBlank() && id !in deletedIds) {
                merged[id] = item
            }
        }
        for (item in fetchedItems) {
            val id = idSelector(item)
            if (id.isNotBlank()) {
                merged[id] = item
            }
        }
        return merged.values.toList()
    }
}

object CacheTtlPolicy {
    const val TTL_STUDENT_STATIC_CATALOG_MS: Long = 10L * 60L * 1000L
    const val TTL_STUDENT_USER_DATA_MS: Long = 5L * 60L * 1000L
    const val TTL_STUDENT_MESSAGES_BG_MS: Long = 10L * 60L * 1000L
    const val TTL_TEACHER_DATA_MS: Long = 2L * 60L * 1000L
    const val TTL_PENDING_STATE_MS: Long = 0L
    const val FORCE_REFRESH_COOLDOWN_MS: Long = 3_000L
    const val NOTIFICATION_DRAWER_REFRESH_COOLDOWN_MS: Long = 30_000L

    fun isFresh(
        lastSyncedAtMs: Long,
        nowMs: Long,
        ttlMs: Long,
        lastInvalidatedAtMs: Long = 0L,
        forceRefresh: Boolean = false
    ): Boolean {
        if (forceRefresh || ttlMs <= 0L) return false
        if (lastSyncedAtMs <= 0L || nowMs < lastSyncedAtMs) return false
        if (lastInvalidatedAtMs > lastSyncedAtMs) return false
        return (nowMs - lastSyncedAtMs) < ttlMs
    }
}

class QuotaBackoffGuard(
    private val defaultCooldownMs: Long = DEFAULT_QUOTA_COOLDOWN_MS
) {
    @Volatile
    private var blockedUntilMs: Long = 0L

    fun tripCooldown(
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = defaultCooldownMs
    ) {
        val nextUntil = nowMs + cooldownMs.coerceAtLeast(0L)
        if (nextUntil > blockedUntilMs) {
            blockedUntilMs = nextUntil
        }
    }

    fun isBlocked(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs < blockedUntilMs
    }

    fun reset() {
        blockedUntilMs = 0L
    }

    companion object {
        const val DEFAULT_QUOTA_COOLDOWN_MS: Long = 90_000L
    }
}
