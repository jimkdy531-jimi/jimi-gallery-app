package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.UploadItem
import com.kimdongyun.jimigallery.core.UploadPlanner
import java.io.ByteArrayOutputStream

/** 사진 → 저용량 썸네일(긴 변 640px, JPEG 70). 서버에는 이것만 올라간다. */
object ThumbnailBuilder {

    fun build(ctx: Context, photo: PhotoInfo, target: Int = UploadPlanner.TARGET_LONG_SIDE): UploadItem? {
        val uri = Uri.parse(photo.uriString)
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            } ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sample = UploadPlanner.thumbSampleSize(bounds.outWidth, bounds.outHeight, target)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            var bmp = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val (w, h) = UploadPlanner.scaledSize(bmp.width, bmp.height, target)
            if (bmp.width != w || bmp.height != h) {
                val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, UploadPlanner.JPEG_QUALITY, out)
            bmp.recycle()
            val bytes = out.toByteArray()
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            UploadItem(
                photo = photo,
                thumbBase64 = b64,
                thumbBytes = bytes.size,
                categoryGuess = com.kimdongyun.jimigallery.core.CategoryClassifier.classify(photo)
            )
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
