package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.kimdongyun.jimigallery.core.CategoryClassifier
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.ThumbAttempt
import com.kimdongyun.jimigallery.core.ThumbFailure
import com.kimdongyun.jimigallery.core.ThumbSource
import com.kimdongyun.jimigallery.core.UploadItem
import com.kimdongyun.jimigallery.core.UploadPlanner
import java.io.ByteArrayOutputStream

/**
 * 사진 → 저용량 썸네일(긴 변 640px, JPEG 70). 서버에는 이것만 올라간다.
 *
 * v1.0.1 까지는 어떤 이유로 실패해도 `null` 만 돌려줘, 서버에 0장이 올라가도 앱은
 * "완료"로 표시했다. 이제는 [buildWithError] 로 실패 이유(예외 클래스명·메시지)를 함께
 * 돌려주고, 열리지 않거나 디코딩되지 않는 사진은 순서대로 폴백을 시도한다.
 *
 * 1) 원래 URI 로 BitmapFactory (inSampleSize 로 크기 먼저 확인)
 * 2) 같은 URI 로 ImageDecoder (Android 9+) — HEIC/AVIF·EXIF 회전 등 BitmapFactory 가 못 여는 형식
 * 3) `content://media/external/images/media/{id}` 로 위 두 가지를 한 번 더
 */
object ThumbnailBuilder {

    /** 썸네일 한 장의 결과. 실패면 [failure] 에 사진 이름·MIME·이유가 들어간다. */
    data class Result(val item: UploadItem?, val failure: ThumbFailure?) {
        val ok: Boolean get() = item != null
        val error: String? get() = failure?.line
    }

    /** 예전 호출부 호환용. 실패는 null. */
    fun build(ctx: Context, photo: PhotoInfo, target: Int = UploadPlanner.TARGET_LONG_SIDE): UploadItem? =
        buildWithError(ctx, photo, target).item

    fun buildWithError(
        ctx: Context,
        photo: PhotoInfo,
        target: Int = UploadPlanner.TARGET_LONG_SIDE
    ): Result {
        val attempt = ThumbAttempt(photo)
        for (candidate in ThumbSource.candidates(photo.uriString, photo.id)) {
            val bmp = try {
                decodeBitmap(ctx, Uri.parse(candidate), target, attempt)
            } catch (e: Exception) {
                attempt.record("사진 열기 실패", e)
                null
            } catch (e: OutOfMemoryError) {
                attempt.record("사진 열기 메모리 부족")
                null
            } ?: continue

            val item = try {
                compressToItem(bmp, photo, target, attempt)
            } catch (e: Exception) {
                attempt.record("썸네일 변환 실패", e)
                null
            } catch (e: OutOfMemoryError) {
                attempt.record("썸네일 변환 메모리 부족")
                null
            }
            if (item != null) return Result(item, null)
        }
        return Result(item = null, failure = attempt.failure())
    }

    // ---------------------------------------------------------------- 디코딩
    /** 성공하면 Bitmap, 실패하면 null. 실패 이유는 [attempt] 에 쌓는다. */
    private fun decodeBitmap(
        ctx: Context,
        uri: Uri,
        target: Int,
        attempt: ThumbAttempt
    ): Bitmap? {
        decodeWithBitmapFactory(ctx, uri, target, attempt)?.let { return it }
        return decodeWithImageDecoder(ctx, uri, target, attempt)
    }

    private fun decodeWithBitmapFactory(
        ctx: Context,
        uri: Uri,
        target: Int,
        attempt: ThumbAttempt
    ): Bitmap? {
        // 1) 크기만 먼저 읽는다.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            val stream = ctx.contentResolver.openInputStream(uri)
            if (stream == null) {
                attempt.record("사진 열기 실패(스트림 없음)")
                return null
            }
            stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        } catch (e: SecurityException) {
            attempt.record("권한 없음", e)
            return null
        } catch (e: Exception) {
            attempt.record("사진 열기 실패", e)
            return null
        } catch (e: OutOfMemoryError) {
            attempt.record("사진 열기 메모리 부족")
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            attempt.record(
                "BitmapFactory 가 크기를 읽지 못함(형식 미지원 가능: ${bounds.outMimeType ?: "알 수 없음"})"
            )
            return null
        }

        // 2) 긴 변이 target 이 되도록 샘플링해서 실제로 픽셀을 읽는다.
        val sample = UploadPlanner.thumbSampleSize(bounds.outWidth, bounds.outHeight, target)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return try {
            val stream = ctx.contentResolver.openInputStream(uri)
            if (stream == null) {
                attempt.record("사진 열기 실패(스트림 없음)")
                return null
            }
            val bmp = stream.use { BitmapFactory.decodeStream(it, null, opts) }
            if (bmp == null || bmp.width <= 0 || bmp.height <= 0) {
                attempt.record("BitmapFactory 변환 실패(형식 미지원 가능)")
                null
            } else {
                bmp
            }
        } catch (e: SecurityException) {
            attempt.record("권한 없음", e)
            null
        } catch (e: Exception) {
            attempt.record("BitmapFactory 변환 실패", e)
            null
        } catch (e: OutOfMemoryError) {
            attempt.record("BitmapFactory 메모리 부족")
            null
        }
    }

    /**
     * Android 9(API 28) 이상 ImageDecoder 폴백.
     * HEIC/AVIF, EXIF 회전, 아주 큰 사진처럼 BitmapFactory 가 실패하는 경우를 건진다.
     * ALLOCATOR_SOFTWARE 로 디코딩해야 [Bitmap.compress] 로 JPEG 을 만들 수 있다.
     */
    private fun decodeWithImageDecoder(
        ctx: Context,
        uri: Uri,
        target: Int,
        attempt: ThumbAttempt
    ): Bitmap? {
        if (Build.VERSION.SDK_INT < ThumbSource.IMAGE_DECODER_MIN_SDK) return null
        return try {
            val source = ImageDecoder.createSource(ctx.contentResolver, uri)
            val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val (w, h) = UploadPlanner.scaledSize(info.size.width, info.size.height, target)
                if (w > 0 && h > 0) decoder.setTargetSize(w, h)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            if (bmp.width <= 0 || bmp.height <= 0) {
                attempt.record("ImageDecoder 결과 없음")
                null
            } else {
                bmp
            }
        } catch (e: Exception) {
            attempt.record("ImageDecoder", e)
            null
        } catch (e: OutOfMemoryError) {
            attempt.record("ImageDecoder 메모리 부족")
            null
        }
    }

    // ---------------------------------------------------------------- 압축
    private fun compressToItem(
        decoded: Bitmap,
        photo: PhotoInfo,
        target: Int,
        attempt: ThumbAttempt
    ): UploadItem? {
        var bmp = decoded
        val (w, h) = UploadPlanner.scaledSize(bmp.width, bmp.height, target)
        if (bmp.width != w || bmp.height != h) {
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        val out = ByteArrayOutputStream()
        val compressed = try {
            bmp.compress(Bitmap.CompressFormat.JPEG, UploadPlanner.JPEG_QUALITY, out)
        } finally {
            bmp.recycle()
        }
        if (!compressed) {
            attempt.record("JPEG 변환 실패(하드웨어 비트맵)")
            return null
        }
        val bytes = out.toByteArray()
        if (bytes.isEmpty()) {
            attempt.record("JPEG 결과가 비었습니다")
            return null
        }
        return UploadItem(
            photo = photo,
            thumbBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
            thumbBytes = bytes.size,
            categoryGuess = CategoryClassifier.classify(photo)
        )
    }
}
