package com.hk1box.tgtv.tg

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

/** Thumbnails and chat photos: downloaded through TDLib, decoded and kept in memory. */
object Images {
    private val cache = object : LruCache<Int, ImageBitmap>(48 shl 20) {
        override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4
    }
    private val miniCache = LruCache<Int, ImageBitmap>(400)
    private val limit = Semaphore(6)

    fun cached(fileId: Int): ImageBitmap? = if (fileId == 0) null else cache.get(fileId)

    suspend fun load(fileId: Int, maxPx: Int = 640): ImageBitmap? {
        if (fileId == 0) return null
        cache.get(fileId)?.let { return it }
        return limit.withPermit {
            val f = runCatching { Tg.send(TdApi.DownloadFile(fileId, 1, 0, 0, true)) }.getOrNull()
            val path = f?.local?.path?.takeIf { f.local.isDownloadingCompleted && it.isNotEmpty() } ?: return null
            withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxPx) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.asImageBitmap()?.also { cache.put(fileId, it) }
            }
        }
    }

    /** Telegram's tiny blurred inline preview, shown until the real thumbnail arrives. */
    fun mini(key: Int, data: ByteArray?): ImageBitmap? {
        if (data == null || data.isEmpty()) return null
        miniCache.get(key)?.let { return it }
        return BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap()?.also { miniCache.put(key, it) }
    }
}
