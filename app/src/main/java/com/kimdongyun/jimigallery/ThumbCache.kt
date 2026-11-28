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

/** 격자용 작은 썸네일 메모리 캐시(사진·동영상 공용). */
class ThumbCache(private val ctx: Context) {

    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 96 * 1024)
    private val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    // 화면을 열었다고 바로 3개 스레드를 만들지 않는다 — 실제로 썸네일을 그릴 때 만든다.
    private var pool: java.util.concurrent.ExecutorService? = null

    private fun executor(): java.util.concurrent.ExecutorService = pool ?: run {
        // 쉬는 스레드는 3초 뒤 스스로 정리된다(오래 켜 둬도 스레드가 쌓이지 않게).
        val exec = java.util.concurrent.ThreadPoolExecutor(
            0, 3, 3L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue()
        )
        exec.threadFactory = java.util.concurrent.ThreadFactory { r ->
            Thread(r, "jimi-thumb").apply { isDaemon = true }
        }
        exec.also { pool = it }
    }
    private val main = Handler(Looper.getMainLooper())

    fun load(photo: PhotoInfo, sizePx: Int, onReady: (Bitmap?) -> Unit) {
        val key = photo.id.toString() + "@" + sizePx + if (photo.isVideo) "v" else "i"
        cache.get(key)?.let { bmp ->
            onReady(bmp)
            return
        }
        executor().execute {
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
            } else if (photo.isVideo) {
                @Suppress("DEPRECATION")
                MediaStore.Video.Thumbnails.getThumbnail(
                    ctx.contentResolver, photo.id, MediaStore.Video.Thumbnails.MINI_KIND, null
                )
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

    /** 화면이 닫히면 스레드를 정리한다(앱을 오래 켜 두어도 스레드가 쌓이지 않게). */
    fun shutdown() {
        cache.evictAll()
        pool?.shutdownNow()
        pool = null
    }
}
