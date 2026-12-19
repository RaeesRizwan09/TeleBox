package com.telebox.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.telebox.app.data.PreferencesStore
import com.telebox.app.data.RustTelegramRepository
import com.telebox.app.data.TeleBoxRustBridgeImpl
import com.telebox.app.data.TelegramRepository
import com.telebox.app.ui.media.RustThumbnailDataSource
import com.telebox.app.ui.media.buildTeleBoxImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TeleBoxApplication : Application(), SingletonImageLoader.Factory {

    /** Application-lifetime scope for the Rust bridge and long-running collectors. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: TelegramRepository
        private set

    lateinit var preferencesStore: PreferencesStore
        private set

    /**
     * Concrete adapter between the Compose state layer and the Rust UniFFI engine.
     * Instantiated once; owns transfer/session bookkeeping for the whole process.
     */
    lateinit var rustBridge: TeleBoxRustBridgeImpl
        private set

    lateinit var rustThumbnailDataSource: RustThumbnailDataSource
        private set

    override fun onCreate() {
        super.onCreate()

        preferencesStore = PreferencesStore(this)
        repository = RustTelegramRepository(this, preferencesStore)
        rustBridge = TeleBoxRustBridgeImpl(
            context = this,
            repository = repository,
            preferencesStore = preferencesStore,
            scope = appScope
        )

        // Coil 3 fetches real MTProto thumbnails through the Rust bridge.
        rustThumbnailDataSource = RustThumbnailDataSource { telegramFileId, _ ->
            runCatching { rustBridge.fetchThumbnailBytes(telegramFileId) }.getOrNull()
        }

        // Warm the local storage summary as soon as the process starts.
        appScope.launch {
            runCatching { rustBridge.refreshAllNodes() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return buildTeleBoxImageLoader(
            context = context,
            rustDataSource = rustThumbnailDataSource
        )
    }
}
