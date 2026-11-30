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

/**
 * 격자용 작은 썸네일 메모리 캐시(사진·동영상 공용).
 *
 * v2.2.1 — 같은 사진을 여러 번 동시에 요청하지 않는다(한 번만 디코딩해 기다리는 칸에 함께 준다).
 * 스크롤을 빠르게 하면 같은 칸이 여러 번 그려지면서 같은 사진을 수십 번 다시 디코딩해
 * 대기열이 밀리고 화면이 끊기던 문제를 막는다.
 */
class ThumbCache(private val ctx: Context) {

    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 96 * 1024)
    private val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    // 화면을 열었다고 바로 스레드를 만들지 않는다 — 실제로 썸네일을 그릴 때 만든다.
    private var pool: java.util.concurrent.ExecutorService? = null

    /** 지금 디코딩 중인 사진과, 끝나면 받을 칸들. */
    private val lock = Any()
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    private fun executor(): java.util.concurrent.ExecutorService = pool ?: run {
        // 쉬는 스레드는 3초 뒤 스스로 정리된다(오래 켜 둬도 스레드가 쌓이지 않게).
        val exec = java.util.concurrent.ThreadPoolExecutor(
            0, 4, 3L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue()
        )
        exec.threadFactory = java.util.concurrent.ThreadFactory { r ->
            Thread(r, "jimi-thumb").apply { isDaemon = true }
        }
        exec.also { pool = it }
    }
    private val main = Handler(Looper.getMainLooper())

    /** 캐시 열쇠(사진 번호 + 칸 크기 + 사진/동영상). 칸이 다른 사진으로 바뀌었는지 볼 때도 쓴다. */
    fun keyOf(photo: PhotoInfo, sizePx: Int): String =
        photo.id.toString() + "@" + sizePx + if (photo.isVideo) "v" else "i"

    /** 이미 메모리에 있으면 바로 준다(스크롤 중 캐시 적중 = 즉시 그리기). */
    fun cached(photo: PhotoInfo, sizePx: Int): Bitmap? = cache.get(keyOf(photo, sizePx))

    fun load(photo: PhotoInfo, sizePx: Int, onReady: (Bitmap?) -> Unit) {
        val key = keyOf(photo, sizePx)
        cache.get(key)?.let { bmp ->
            onReady(bmp)
            return
        }
        val start = synchronized(lock) {
            val already = waiting[key]
            if (already != null) {
                already.add(onReady)
                false
            } else {
                waiting[key] = mutableListOf(onReady)
                true
            }
        }
        if (!start) return
        executor().execute {
            val bmp = decode(photo, sizePx)
            if (bmp != null) cache.put(key, bmp)
            val ready = synchronized(lock) { waiting.remove(key) }
            main.post { ready?.forEach { it(bmp) } }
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
        synchronized(lock) { waiting.clear() }
        pool?.shutdownNow()
        pool = null
    }
}
