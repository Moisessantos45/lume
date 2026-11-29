package com.example.lume.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object CoverCache {
    private val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSize = (maxMemory / 10).coerceAtLeast(1024 * 8) // ~10% de la RAM disponible

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSize) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    suspend fun loadCover(
        context: Context,
        trackUri: String,
        targetWidth: Int = 180,
        targetHeight: Int = 180
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (trackUri.isBlank()) return@withContext null

        val cacheKey = "${trackUri}_${targetWidth}x${targetHeight}"
        synchronized(memoryCache) {
            memoryCache.get(cacheKey)?.let { cached ->
                if (!cached.isRecycled) return@withContext cached
            }
        }

        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, Uri.parse(trackUri))
            val artBytes = retriever.embeddedPicture
            retriever.release()

            if (artBytes == null || artBytes.isEmpty()) return@withContext null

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
            }
            decoded
        } catch (_: Exception) {
            null
        }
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
