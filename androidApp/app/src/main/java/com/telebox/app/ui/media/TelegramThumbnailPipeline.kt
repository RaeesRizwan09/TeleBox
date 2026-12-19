package com.telebox.app.ui.media

import androidx.compose.runtime.Immutable
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.Options
import coil3.request.crossfade
import okio.Buffer
import okio.Path.Companion.toOkioPath

/**
 * Stable Coil 3 request model keyed strictly by persistent Telegram file ID
 * (never transient message/session pointers).
 */
@Immutable
data class TelegramThumbnailKey(
    val telegramFileId: String,
    val preferredSizePx: Int = 320,
    val mimeHint: String = "image/jpeg"
) {
    val cacheKey: String get() = "tg_thumb_${telegramFileId}_$preferredSizePx"
}

/**
 * Bridge interface implemented by your UniFFI Rust MTProto repository.
 */
fun interface RustThumbnailDataSource {
    /**
     * Streams thumbnail bytes for [telegramFileId] via grammers MTProto.
     * Should run on a background dispatcher or suspending Tokio bridge.
     */
    suspend fun fetchThumbnailBytes(telegramFileId: String, maxSizePx: Int): ByteArray?
}

/**
 * Required in Coil 3 so custom models are stored in MemoryCache across recompositions.
 */
class TelegramThumbnailKeyer : Keyer<TelegramThumbnailKey> {
    override fun key(data: TelegramThumbnailKey, options: Options): String = data.cacheKey
}

/**
 * Custom Coil 3 Fetcher that checks Coil's DiskCache first and only invokes the
 * local Rust MTProto engine on a true cache miss.
 */
class TelegramThumbnailFetcher(
    private val data: TelegramThumbnailKey,
    private val options: Options,
    private val diskCache: DiskCache?,
    private val rustDataSource: RustThumbnailDataSource
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val cacheKey = options.diskCacheKey ?: data.cacheKey

        // 1. Fast path: serve decoded bytes directly from Coil's DiskCache
        if (options.diskCachePolicy.readEnabled) {
            diskCache?.openSnapshot(cacheKey)?.let { snapshot ->
                return SourceFetchResult(
                    source = ImageSource(
                        file = snapshot.data,
                        fileSystem = options.fileSystem,
                        diskCacheKey = cacheKey,
                        closeable = snapshot
                    ),
                    mimeType = data.mimeHint,
                    dataSource = DataSource.DISK
                )
            }
        }

        // 2. Cache miss: pull thumbnail bytes from the Rust MTProto engine
        val rawBytes = rustDataSource.fetchThumbnailBytes(
            telegramFileId = data.telegramFileId,
            maxSizePx = data.preferredSizePx
        ) ?: return null

        if (rawBytes.isEmpty()) return null

        // 3. Persist to DiskCache atomically for future sessions
        if (options.diskCachePolicy.writeEnabled && diskCache != null) {
            val committedSnapshot = writeToDiskCache(diskCache, cacheKey, rawBytes)
            if (committedSnapshot != null) {
                return SourceFetchResult(
                    source = ImageSource(
                        file = committedSnapshot.data,
                        fileSystem = options.fileSystem,
                        diskCacheKey = cacheKey,
                        closeable = committedSnapshot
                    ),
                    mimeType = data.mimeHint,
                    dataSource = DataSource.NETWORK
                )
            }
        }

        // 4. Fallback if disk cache is disabled or locked by a concurrent edit
        return SourceFetchResult(
            source = ImageSource(
                source = Buffer().apply { write(rawBytes) },
                fileSystem = options.fileSystem
            ),
            mimeType = data.mimeHint,
            dataSource = DataSource.NETWORK
        )
    }

    private fun writeToDiskCache(
        cache: DiskCache,
        key: String,
        bytes: ByteArray
    ): DiskCache.Snapshot? {
        val editor = cache.openEditor(key) ?: return null
        return try {
            options.fileSystem.write(editor.data) {
                write(bytes)
            }
            editor.commitAndOpenSnapshot()
        } catch (_: Throwable) {
            editor.abort()
            null
        }
    }

    class Factory(
        private val rustDataSource: RustThumbnailDataSource
    ) : Fetcher.Factory<TelegramThumbnailKey> {
        override fun create(
            data: TelegramThumbnailKey,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = TelegramThumbnailFetcher(
            data = data,
            options = options,
            diskCache = imageLoader.diskCache,
            rustDataSource = rustDataSource
        )
    }
}

/**
 * Call once from your Application class (implementing SingletonImageLoader.Factory)
 * or via setSingletonImageLoaderFactory in your root composable.
 */
fun buildTeleBoxImageLoader(
    context: PlatformContext,
    rustDataSource: RustThumbnailDataSource,
    diskCacheMaxBytes: Long = 256L * 1024L * 1024L // 256 MB dedicated thumbnail cache
): ImageLoader {
    return ImageLoader.Builder(context)
        .components {
            add(TelegramThumbnailKeyer())
            add(TelegramThumbnailFetcher.Factory(rustDataSource))
        }
        .memoryCachePolicy(CachePolicy.ENABLED)
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context, 0.25)
                .strongReferencesEnabled(true)
                .build()
        }
        .diskCachePolicy(CachePolicy.ENABLED)
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("telebox_thumb_cache").toOkioPath())
                .maxSizeBytes(diskCacheMaxBytes)
                .build()
        }
        .crossfade(180)
        .build()
}
