package com.example.core

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.File

/**
 * Shared LRU disk cache (50 MB) for Media3 video playback so rewatching or seeking
 * within course videos serves cached chunks from disk rather than re-egressing Supabase Storage.
 */
@OptIn(UnstableApi::class)
object VideoPlayerCache {
    private const val MAX_CACHE_BYTES = 50L * 1024L * 1024L
    private const val CACHE_DIR_NAME = "svt_exo_cache"

    @Volatile
    private var cache: SimpleCache? = null
    private val lock = Any()

    private fun getOrCreateCache(context: Context): SimpleCache {
        cache?.let { return it }
        synchronized(lock) {
            cache?.let { return it }
            val appContext = context.applicationContext
            val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME)
            val created = SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                StandaloneDatabaseProvider(appContext)
            )
            cache = created
            return created
        }
    }

    fun buildMediaSourceFactory(context: Context): DefaultMediaSourceFactory {
        val appContext = context.applicationContext
        val upstreamFactory = DefaultDataSource.Factory(appContext)
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(getOrCreateCache(appContext))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultMediaSourceFactory(cacheDataSourceFactory)
    }
}
