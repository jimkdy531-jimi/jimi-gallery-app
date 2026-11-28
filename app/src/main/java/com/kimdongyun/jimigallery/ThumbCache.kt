package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.kimdongyun.jimigallery.core.PhotoInfo
import java.util.concurrent.Executors

/** 격자용 작은 썸네일 메모리 캐시. */
class ThumbCache(private val ctx: Context) {

    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 96 * 1024)
    private val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(photo: PhotoInfo, sizePx: Int, onReady: (Bitmap?) -> Unit) {
        val key = photo.id.toString() + "@" + sizePx
        cache.get(key)?.let { bmp ->
            onReady(bmp)
            return
        }
        pool.execute {
            val bmp = decode(photo, sizePx)
            if (bmp != null) cache.put(key, bmp)
            main.post { onReady(bmp) }
        }
    }

    private fun decode(photo: PhotoInfo, sizePx: Int): Bitmap? {
        val uri = Uri.parse(photo.uriString)
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                ctx.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(
                    ctx.contentResolver, photo.id, MediaStore.Images.Thumbnails.MINI_KIND, null
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    fun clear() = cache.evictAll()
}
