package com.example.lume

import android.app.Application
import android.content.ComponentCallbacks2
import com.example.lume.data.VectorSearchManager
import com.example.lume.services.PlaybackService
import com.example.lume.util.CoverCache

class LumeApplication : Application() {

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        CoverCache.trimMemory(level)

        val isRadioActivelyPlaying =
            PlaybackService.playerViewModelInstance?.isInfiniteRadioEnabled == true &&
                PlaybackService.playerInstance?.isPlaying == true

        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                VectorSearchManager.invalidateCache()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !isRadioActivelyPlaying -> {
                VectorSearchManager.invalidateCache()
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        CoverCache.clearMemoryCache()
        VectorSearchManager.invalidateCache()
    }
}
