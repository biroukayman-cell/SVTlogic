package com.example.data.offline

import android.content.Context
import android.content.SharedPreferences
import com.example.core.SupabaseClientProvider
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File

data class CachedSnapshot<T>(
    val data: T,
    val syncedAtMs: Long
)

/**
 * Lightweight persistent disk cache for Postgrest table snapshots and sync timestamps.
 * Avoids re-downloading unchanged collections across process restarts and background resumes.
 */
class LocalSyncCacheStore(context: Context) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.filesDir, "sync_cache_v1").apply { mkdirs() }
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private fun safeKeyName(key: String): String =
        key.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(140).ifBlank { "default" }

    @PublishedApi
    internal fun readRaw(key: String): Pair<String, Long>? {
        val safeKey = safeKeyName(key)
        synchronized(lock) {
            val file = File(cacheDir, "$safeKey.json")
            if (!file.exists()) return null
            val raw = runCatching { file.readText() }.getOrNull() ?: return null
            val ts = prefs.getLong(tsKey(safeKey), 0L)
            return raw to ts
        }
    }

    @PublishedApi
    internal fun writeRaw(key: String, payloadJson: String, syncedAtMs: Long) {
        val safeKey = safeKeyName(key)
        synchronized(lock) {
            runCatching {
                val target = File(cacheDir, "$safeKey.json")
                val tmp = File(cacheDir, "$safeKey.json.tmp")
                tmp.writeText(payloadJson)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                prefs.edit().putLong(tsKey(safeKey), syncedAtMs).apply()
            }
        }
    }

    inline fun <reified T> read(key: String): CachedSnapshot<T>? {
        val (raw, ts) = readRaw(key) ?: return null
        val decoded = runCatching {
            SupabaseClientProvider.json.decodeFromString<T>(raw)
        }.getOrNull() ?: return null
        return CachedSnapshot(data = decoded, syncedAtMs = ts)
    }

    inline fun <reified T> write(
        key: String,
        value: T,
        syncedAtMs: Long = System.currentTimeMillis()
    ) {
        val encoded = runCatching {
            SupabaseClientProvider.json.encodeToString(value)
        }.getOrNull() ?: return
        writeRaw(key, encoded, syncedAtMs)
    }

    fun getLastSyncedAtMs(key: String): Long {
        val safeKey = safeKeyName(key)
        synchronized(lock) {
            return prefs.getLong(tsKey(safeKey), 0L)
        }
    }

    fun touchSyncedAtMs(key: String, syncedAtMs: Long = System.currentTimeMillis()) {
        val safeKey = safeKeyName(key)
        synchronized(lock) {
            prefs.edit().putLong(tsKey(safeKey), syncedAtMs).apply()
        }
    }

    fun invalidate(key: String) {
        val safeKey = safeKeyName(key)
        synchronized(lock) {
            prefs.edit().remove(tsKey(safeKey)).apply()
        }
    }

    fun saveCachedUserRoleStatus(userId: String, role: String, teacherStatus: String) {
        if (userId.isBlank()) return
        prefs.edit()
            .putString(roleKey(userId), role)
            .putString(statusKey(userId), teacherStatus)
            .putLong(roleTsKey(userId), System.currentTimeMillis())
            .apply()
    }

    fun getCachedUserRoleStatus(userId: String, maxAgeMs: Long = ROLE_STATUS_TTL_MS): Pair<String, String>? {
        if (userId.isBlank()) return null
        val ts = prefs.getLong(roleTsKey(userId), 0L)
        if (ts <= 0L || System.currentTimeMillis() - ts > maxAgeMs) return null
        val role = prefs.getString(roleKey(userId), null) ?: return null
        val status = prefs.getString(statusKey(userId), null) ?: return null
        return role to status
    }

    companion object {
        private const val PREFS_NAME = "bioterre_sync_cache_meta"
        private const val ROLE_STATUS_TTL_MS = 12L * 60L * 60L * 1000L

        private fun tsKey(safeKey: String) = "ts_$safeKey"
        private fun roleKey(uid: String) = "role_${uid.take(64)}"
        private fun statusKey(uid: String) = "status_${uid.take(64)}"
        private fun roleTsKey(uid: String) = "role_ts_${uid.take(64)}"
    }
}
