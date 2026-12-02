package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.kimdongyun.jimigallery.core.PhotoInfo

/**
 * v2.2.5 — 사진 크게 보기용 비트맵 캐시.
 *
 * ViewPager2 는 화면에 보이는 사진과 앞뒤 한 장(offscreenPageLimit = 1)을 미리 만든다.
 * 그때 디코딩한 비트맵을 여기에 담아 두어, 손가락으로 밀어 옆 사진이 들어올 때 다시 디코딩하지
 * 않는다(끊김·깜빡임 없이 따라 넘어오게 하는 핵심). 메모리를 아끼려 최근 네 장만 남긴다.
 */
class PhotoPageImages {

    private val cache = object : LinkedHashMap<String, Bitmap>(CACHE_PAGES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean {
            if (size > CACHE_PAGES) return true
            var bytes = 0L
            for (b in values) bytes += b.byteCount
            // 낮은 기기(갤럭시 A16)에서 세 장을 함께 들고도 메모리가 남도록 상한을 둔다.
            return bytes > MAX_BYTES && size > 2
        }
    }

    /** 이미 디코딩해 둔 사진(없으면 null). */
    fun cached(p: PhotoInfo, degrees: Int): Bitmap? =
        synchronized(cache) { cache[keyOf(p, degrees)] }

    /**
     * 사진을 화면 크기에 맞춰 디코딩한다. 이미 있으면 그 비트맵을 그대로 돌려준다.
     * [degrees] 는 볼 때만 돌려 보는 각도(파일은 그대로).
     */
    fun load(ctx: Context, p: PhotoInfo, widthPx: Int, heightPx: Int, degrees: Int): Bitmap? {
        cached(p, degrees)?.let { return it }
        val bmp = decode(ctx, p, widthPx, heightPx, degrees) ?: return null
        synchronized(cache) { cache[keyOf(p, degrees)] = bmp }
        return bmp
    }

    /** 캐시를 비운다(비트맵은 화면이 놓아 준 뒤 GC 가 회수한다). */
    fun clear() {
        synchronized(cache) { cache.clear() }
    }

    private fun keyOf(p: PhotoInfo, degrees: Int): String = "${p.id}:${p.size}:${degrees}"

    private fun decode(ctx: Context, p: PhotoInfo, widthPx: Int, heightPx: Int, degrees: Int): Bitmap? {
        return try {
            val uri = Uri.parse(p.uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            val longSide = maxOf(bounds.outWidth, bounds.outHeight)
            // 화면 크기만큼만 디코딩한다. 원본 그대로(1200만 화소면 약 48MB)를 세 장 들고 있으면
            // 낮은 기기에서 메모리가 버티지 못한다. 화면에 그리는 크기와 같으면 눈으로도 같다.
            val target = maxOf(widthPx, heightPx)
            while (longSide > 0 && longSide / sample > target && sample < 8) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val base = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            if (degrees == 0) base else rotate(base, degrees)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** 보기용으로만 돌린다(파일은 그대로 — 저장하려면 편집에서). */
    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        return try {
            val m = android.graphics.Matrix()
            m.postRotate(degrees.toFloat())
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        } catch (e: Exception) {
            src
        } catch (e: OutOfMemoryError) {
            src
        }
    }

    companion object {
        /** 한 번에 들고 있는 비트맵 수(지금 사진 + 앞뒤). */
        const val CACHE_PAGES = 4

        /** 캐시가 쓸 수 있는 메모리 상한(비트맵 몇 장). */
        const val MAX_BYTES = 64L * 1024L * 1024L
    }
}
