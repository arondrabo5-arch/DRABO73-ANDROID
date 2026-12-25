package com.drabo73.vip.pronos

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.drabo73.vip.pronos.data.local.DraboDatabase
import com.drabo73.vip.pronos.data.local.PreferencesManager
import com.drabo73.vip.pronos.util.Constants

class Drabo73Application : Application(), ImageLoaderFactory {

    lateinit var preferencesManager: PreferencesManager
        private set

    val database: DraboDatabase by lazy {
        DraboDatabase.getDatabase(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        preferencesManager = PreferencesManager(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(SvgDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve(Constants.IMAGE_CACHE_DIR))
                    .maxSizeBytes(Constants.IMAGE_CACHE_MAX_BYTES)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(180)
            .build()
    }

    companion object {
        lateinit var instance: Drabo73Application
            private set
    }
}
