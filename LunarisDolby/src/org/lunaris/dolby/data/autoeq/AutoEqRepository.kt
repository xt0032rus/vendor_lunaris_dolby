/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lunaris.dolby.data.autoeq

import android.content.Context
import android.util.LruCache
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AutoEqRepository(private val context: Context) {
    private val cache = AutoEqCache(context)
    private val api = AutoEqApi(AutoEqDownloader(context))
    
    private val memoryCache = LruCache<String, AutoEqProfile>(50)
    @Volatile private var cachedIndex: List<IndexEntry> = emptyList()
    private val downloadMutex = Mutex()
    private val indexMutex = Mutex()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        val disk = recover { cache.loadIndex()?.profiles }.orEmpty()
        cachedIndex = disk.ifEmpty {
            recover {
                context.assets.open("autoeq_index.json.gz").use { raw ->
                    GZIPInputStream(raw).bufferedReader().use { reader ->
                        AutoEqIndex.fromJson(reader.readText()).profiles
                    }
                }
            }.orEmpty()
        }.distinctBy { it.id }
    }

    /** Optional refresh after the local catalogue has already been published to the UI. */
    suspend fun refreshIndex(): Boolean = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            recover {
                val localMeta = recover { cache.loadMetadata() }
                val remoteMetaString = api.getMetadata() ?: return@recover false
                val remoteMeta = AutoEqMetadata.fromJson(remoteMetaString)
                if (localMeta?.indexHash == remoteMeta.indexHash && cachedIndex.isNotEmpty()) {
                    return@recover false
                }
                val remoteIndexString = api.getIndex() ?: return@recover false
                val newIndex = AutoEqIndex.fromJson(remoteIndexString)
                if (newIndex.profiles.isEmpty()) return@recover false
                cache.saveIndex(newIndex)
                cache.saveMetadata(remoteMeta)
                cachedIndex = newIndex.profiles.distinctBy { it.id }
                true
            } ?: false
        }
    }

    private suspend fun <T> recover(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        org.lunaris.dolby.DolbyConstants.dlog("AutoEqRepository", "Local/remote index unavailable: ${e.message}")
        null
    }

    fun search(query: String): List<IndexEntry> {
        return AutoEqSearch.search(query, cachedIndex)
    }

    suspend fun getProfile(id: String): AutoEqProfile? = withContext(Dispatchers.IO) {
        memoryCache.get(id)?.let { return@withContext it }
        
        val diskProfile = recover { cache.loadProfile(id) }
        if (diskProfile != null) {
            memoryCache.put(id, diskProfile)
            return@withContext diskProfile
        }
        
        downloadMutex.withLock {
            val remoteString = api.getProfile(id) ?: return@withContext null
            val profile = AutoEqProfile.fromJson(remoteString)
            
            cache.saveProfile(profile)
            memoryCache.put(id, profile)
            
            return@withContext profile
        }
    }
}
