package com.telebox.app.ui.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Stable Coil 3 request model keyed strictly by persistent Telegram file ID
 * (never transient message/session pointers).
 */
@Immutable
data class TelegramThumbnailKey(
    val telegramFileId: String,
    val preferredSizePx: Int = 320,
    val mimeHint: String = "image/jpeg",
    val isVideo: Boolean = false,
    val localFilePath: String? = null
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
 * Coordinates remote thumbnail fetches across all Coil requests:
 * - Throttles MTProto traffic to four concurrent lanes.
 * - Coalesces duplicate in-flight requests for the same cache key.
 */
private class ThumbnailFetchCoordinator(
    private val rustDataSource: RustThumbnailDataSource
) {
    private val laneSemaphore = Semaphore(4)
    private val inFlightMutex = Mutex()
    private val inFlight = mutableMapOf<String, Deferred<ByteArray?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun fetchRemote(
        cacheKey: String,
        telegramFileId: String,
        maxSizePx: Int
    ): ByteArray? {
        val deferred = inFlightMutex.withLock {
            inFlight[cacheKey] ?: createTask(cacheKey, telegramFileId, maxSizePx).also { task ->
                inFlight[cacheKey] = task
            }
        }
        return try {
            deferred.await()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private fun createTask(
        cacheKey: String,
        telegramFileId: String,
        maxSizePx: Int
    ): Deferred<ByteArray?> {
        var taskRef: Deferred<ByteArray?>? = null
        val task = scope.async(start = CoroutineStart.LAZY) {
            try {
                laneSemaphore.withPermit {
                    runCatching {
                        rustDataSource.fetchThumbnailBytes(telegramFileId, maxSizePx)
                    }.getOrNull()
                }
            } finally {
                inFlightMutex.withLock {
                    if (inFlight[cacheKey] === taskRef) {
                        inFlight.remove(cacheKey)
                    }
                }
            }
        }
        taskRef = task
        task.start()
        return task
    }
}

/**
 * Custom Coil 3 Fetcher that checks Coil's DiskCache first, extracts local
 * video covers when available, and only invokes the Rust MTProto engine on a
 * true cache miss.
 */
private class TelegramThumbnailFetcher(
    private val data: TelegramThumbnailKey,
    private val options: Options,
    private val diskCache: DiskCache?,
    private val coordinator: ThumbnailFetchCoordinator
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

        // 2. Local video cover extraction (API 26-safe; avoids network when a local copy exists)
        if (data.isVideo && !data.localFilePath.isNullOrBlank()) {
            val localBytes = withContext(Dispatchers.IO) {
                extractLocalVideoCover(data.localFilePath, data.preferredSizePx)
            }
            if (localBytes != null) {
                val localMime = sniffImageMimeType(localBytes)
                if (localMime != null) {
                    return resultFromValidatedBytes(
                        bytes = localBytes,
                        cacheKey = cacheKey,
                        dataSource = DataSource.DISK,
                        mimeType = localMime
                    )
                }
            }
        }

        // 3. Cache miss: pull thumbnail bytes from the throttled Rust MTProto engine
        val rawBytes = coordinator.fetchRemote(
            cacheKey = cacheKey,
            telegramFileId = data.telegramFileId,
            maxSizePx = data.preferredSizePx
        ) ?: return null
        if (rawBytes.isEmpty()) return null

        // 4. Validate the image header before caching or handing bytes to the decoder
        val mime = sniffImageMimeType(rawBytes) ?: return null

        return resultFromValidatedBytes(
            bytes = rawBytes,
            cacheKey = cacheKey,
            dataSource = DataSource.NETWORK,
            mimeType = mime
        )
    }

    private fun resultFromValidatedBytes(
        bytes: ByteArray,
        cacheKey: String,
        dataSource: DataSource,
        mimeType: String
    ): FetchResult {
        if (options.diskCachePolicy.writeEnabled && diskCache != null) {
            val committedSnapshot = writeToDiskCache(diskCache, cacheKey, bytes)
            if (committedSnapshot != null) {
                return SourceFetchResult(
                    source = ImageSource(
                        file = committedSnapshot.data,
                        fileSystem = options.fileSystem,
                        diskCacheKey = cacheKey,
                        closeable = committedSnapshot
                    ),
                    mimeType = mimeType,
                    dataSource = dataSource
                )
            }
        }

        return SourceFetchResult(
            source = ImageSource(
                source = Buffer().apply { write(bytes) },
                fileSystem = options.fileSystem
            ),
            mimeType = mimeType,
            dataSource = dataSource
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
        private val coordinator: ThumbnailFetchCoordinator
    ) : Fetcher.Factory<TelegramThumbnailKey> {
        override fun create(
            data: TelegramThumbnailKey,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = TelegramThumbnailFetcher(
            data = data,
            options = options,
            diskCache = imageLoader.diskCache,
            coordinator = coordinator
        )
    }
}

internal fun sniffImageMimeType(bytes: ByteArray): String? {
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    ) {
        return "image/jpeg"
    }
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() &&
        bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() &&
        bytes[7] == 0x0A.toByte()
    ) {
        return "image/png"
    }
    if (bytes.size >= 6) {
        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        if (header == "GIF87a" || header == "GIF89a") return "image/gif"
    }
    if (bytes.size >= 12) {
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val webp = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff == "RIFF" && webp == "WEBP") return "image/webp"

        val ftyp = String(bytes, 4, 4, Charsets.US_ASCII)
        if (ftyp == "ftyp") {
            val brand = String(bytes, 8, 4, Charsets.US_ASCII)
            if (brand == "avif" || brand == "avis") return "image/avif"
            if (brand in setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1")) {
                return "image/heic"
            }
        }
    }
    if (bytes.size >= 2 &&
        bytes[0] == 0x42.toByte() &&
        bytes[1] == 0x4D.toByte()
    ) {
        return "image/bmp"
    }
    return null
}

/**
 * Extracts a JPEG cover from a locally downloaded video using only API 26-safe
 * methods (no getScaledFrameAtTime). Returns null on any decode/extract failure.
 */
private fun extractLocalVideoCover(path: String, preferredSizePx: Int): ByteArray? {
    val file = File(path)
    if (!file.isFile || file.length() <= 0L) return null

    val retriever = MediaMetadataRetriever()
    var frame: Bitmap? = null
    var scaled: Bitmap? = null
    return try {
        retriever.setDataSource(path)
        frame = retriever.getFrameAtTime(
            1_000_000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        ) ?: retriever.frameAtTime
        val source = frame ?: return null
        scaled = scaleForTile(source, preferredSizePx)
        val output = ByteArrayOutputStream()
        if (!scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)) return null
        output.toByteArray().takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    } finally {
        if (scaled != null && scaled !== frame) {
            runCatching { scaled?.recycle() }
        }
        frame?.let { bitmap -> runCatching { bitmap.recycle() } }
        runCatching { retriever.release() }
    }
}

private fun scaleForTile(source: Bitmap, preferredSizePx: Int): Bitmap {
    val target = preferredSizePx.coerceAtLeast(1)
    val maxDimension = maxOf(source.width, source.height)
    if (maxDimension <= 0 || maxDimension <= target) return source
    val width = (source.width.toLong() * target / maxDimension).toInt().coerceAtLeast(1)
    val height = (source.height.toLong() * target / maxDimension).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(source, width, height, true)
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
    val coordinator = ThumbnailFetchCoordinator(rustDataSource)
    return ImageLoader.Builder(context)
        .components {
            add(TelegramThumbnailKeyer())
            add(TelegramThumbnailFetcher.Factory(coordinator))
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
