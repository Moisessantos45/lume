package com.example.lume.util

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

object CoverCache {
    private const val MAX_DISK_CACHE_FILES = 600
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    // Cap at 24 MB (~200 covers at 240x240 RGB_565) to keep process RSS low for Android LMK
    private val cacheSizeKb = (maxMemoryKb / 12).coerceIn(4 * 1024, 24 * 1024)

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return (bitmap.byteCount / 1024).coerceAtLeast(1)
        }
    }

    // Negative cache for tracks without embedded artwork to avoid reopening MediaMetadataRetriever on scroll
    private val noCoverCache = LruCache<String, Boolean>(2000)

    // Bound concurrent native MediaMetadataRetriever instances during fast scrolling
    private val decodeSemaphore = Semaphore(3)

    @Volatile
    private var diskWritesSincePrune = 0

    fun clearMemoryCache() {
        synchronized(memoryCache) {
            memoryCache.evictAll()
        }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        synchronized(memoryCache) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    memoryCache.evictAll()
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                    memoryCache.trimToSize(memoryCache.maxSize() / 2)
                }
            }
        }
    }

    suspend fun loadCover(
        context: Context,
        trackUri: String,
        targetWidth: Int = 240,
        targetHeight: Int = 240
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (trackUri.isBlank()) return@withContext null

        val cacheKey = "${trackUri}_${targetWidth}x${targetHeight}"
        synchronized(memoryCache) {
            memoryCache.get(cacheKey)?.let { cached ->
                if (!cached.isRecycled) return@withContext cached
            }
        }
        synchronized(noCoverCache) {
            if (noCoverCache.get(trackUri) == true) return@withContext null
        }

        decodeSemaphore.withPermit {
            // Double-check after acquiring permit in case another coroutine already decoded it
            synchronized(memoryCache) {
                memoryCache.get(cacheKey)?.let { cached ->
                    if (!cached.isRecycled) return@withPermit cached
                }
            }
            synchronized(noCoverCache) {
                if (noCoverCache.get(trackUri) == true) return@withPermit null
            }

            val diskFile = getDiskCacheFile(context, cacheKey)
            if (diskFile != null && diskFile.exists() && diskFile.length() > 0L) {
                val fromDisk = decodeFromDisk(diskFile)
                if (fromDisk != null) {
                    synchronized(memoryCache) {
                        memoryCache.put(cacheKey, fromDisk)
                    }
                    return@withPermit fromDisk
                } else {
                    diskFile.delete()
                }
            }

            var retriever: MediaMetadataRetriever? = null
            try {
                retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, Uri.parse(trackUri))
                val artBytes = retriever.embeddedPicture

                if (artBytes == null || artBytes.isEmpty()) {
                    synchronized(noCoverCache) { noCoverCache.put(trackUri, true) }
                    return@withPermit null
                }

                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, options)

                options.inSampleSize = calculateInSampleSize(options, targetWidth, targetHeight)
                options.inJustDecodeBounds = false
                options.inPreferredConfig = Bitmap.Config.RGB_565

                val decoded = BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, options)
                if (decoded != null) {
                    synchronized(memoryCache) {
                        memoryCache.put(cacheKey, decoded)
                    }
                    if (diskFile != null) {
                        writeToDisk(diskFile, decoded)
                    }
                }
                decoded
            } catch (_: Exception) {
                null
            } finally {
                try {
                    retriever?.release()
                } catch (_: Exception) {}
            }
        }
    }

    private fun getDiskCacheFile(context: Context, cacheKey: String): File? {
        return try {
            val dir = File(context.cacheDir, "covers")
            if (!dir.exists()) dir.mkdirs()
            File(dir, "${hashKey(cacheKey)}.jpg")
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeFromDisk(file: File): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeToDisk(file: File, bitmap: Bitmap) {
        try {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                out.flush()
            }
            if (!tmp.renameTo(file)) {
                tmp.delete()
            } else {
                diskWritesSincePrune++
                if (diskWritesSincePrune >= 50) {
                    diskWritesSincePrune = 0
                    file.parentFile?.let { pruneDiskCache(it) }
                }
            }
        } catch (_: Exception) {}
    }

    private fun pruneDiskCache(dir: File) {
        try {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") } ?: return
            if (files.size <= MAX_DISK_CACHE_FILES) return
            files.sortBy { it.lastModified() }
            val toDelete = files.size - (MAX_DISK_CACHE_FILES - 100)
            for (i in 0 until toDelete.coerceAtMost(files.size)) {
                files[i].delete()
            }
        } catch (_: Exception) {}
    }

    private fun hashKey(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until 16) {
            sb.append(String.format("%02x", digest[i]))
        }
        return sb.toString()
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
