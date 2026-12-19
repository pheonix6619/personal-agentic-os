package com.agenticos.app

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import com.agenticos.app.data.voice.OnDeviceVoiceCoordinator
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Named

@HiltAndroidApp
class AgenticOsApp : Application(), ImageLoaderFactory {

    @Inject
    @Named("standard")
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var voiceCoordinator: OnDeviceVoiceCoordinator

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .crossfade(true)
            .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::voiceCoordinator.isInitialized) {
            voiceCoordinator.onTrimMemory(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::voiceCoordinator.isInitialized) {
            voiceCoordinator.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        }
    }
}
