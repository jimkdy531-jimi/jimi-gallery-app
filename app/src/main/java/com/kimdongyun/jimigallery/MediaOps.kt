package com.kimdongyun.jimigallery

import android.app.Activity
import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.RenameRules
import com.kimdongyun.jimigallery.core.TextUtil
import java.io.FileOutputStream
import kotlin.math.max

/** 파일 작업 결과 — 성공/실패/추가 권한이 필요한 파일. */
data class OpsResult(
    val ok: Int = 0,
    val failed: Int = 0,
    val needPermission: List<Uri> = emptyList()
) {
    val needsPermission: Boolean get() = needPermission.isNotEmpty()
}

/**
 * 사진 파일 다루기 — v2.2.0 (앨범 이동·복사·이름 바꾸기·배경화면·PDF·인쇄).
 *
 * Android 10+ 에서는 다른 앱이 만든 사진을 곧바로 옮길 수 없어 `SecurityException` 이 난다.
 * 그때는 예외를 삼키지 않고 [OpsResult.needPermission] 으로 돌려주고, 화면이
 * `MediaStore.createWriteRequest` 확인창을 띄운 뒤 '허용'을 받아 다시 부른다.
 */
class MediaOps(private val ctx: Context) {

    private val resolver get() = ctx.contentResolver

    private fun imagesCollection(): Uri =
        if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    private fun videosCollection(): Uri =
        if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    /** RELATIVE_PATH 로 쓸 수 있게 다듬는다(`DCIM/가족/`). */
    fun normalizeFolder(path: String): String {
        val clean = path.trim().trim('/').replace(Regex("/+"), "/")
        if (clean.isEmpty()) return "Pictures/JimiGallery/"
        val withBase = if (clean.substringBefore('/') in PUBLIC_TOPS) clean else "Pictures/$clean"
        return "$withBase/"
    }

    /** 사진을 다른 앨범(폴더)으로 **옮긴다**(파일은 하나, 자리만 이동). */
    fun move(photos: List<PhotoInfo>, target: String): OpsResult {
        val dir = normalizeFolder(target)
        var ok = 0
        var failed = 0
        val need = ArrayList<Uri>()
        for (p in photos) {
            val uri = Uri.parse(p.uriString)
            if (p.relPath.equals(dir, true)) {
                ok++
                continue
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
            }
            try {
                resolver.update(uri, values, null, null)
                ok++
            } catch (e: SecurityException) {
                need.add(uri)
            } catch (e: Exception) {
                failed++
            }
        }
        return OpsResult(ok, failed, need)
    }

    /** 사진을 다른 앨범으로 **복사한다**(원본 유지). */
    fun copy(photos: List<PhotoInfo>, target: String, baseName: String? = null): OpsResult {
        val dir = normalizeFolder(target)
        var ok = 0
        var failed = 0
        val used = HashSet<String>()
        for ((i, p) in photos.withIndex()) {
            try {
                val (base, ext) = RenameRules.split(p.name)
                val wanted = if (baseName.isNullOrBlank()) p.name
                else RenameRules.withExtension(
                    baseName + RenameRules.sequenceSuffix(i + 1, photos.size, baseName), ext.ifBlank { ".jpg" }
                )
                val name = uniqueName(dir, wanted, used)
                val collection = if (p.isVideo) videosCollection() else imagesCollection()
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, p.mime.ifBlank { if (p.isVideo) "video/mp4" else "image/jpeg" })
                    if (Build.VERSION.SDK_INT >= 29) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    if (p.time > 0) {
                        if (p.isVideo) put(MediaStore.Video.Media.DATE_TAKEN, p.time)
                        else put(MediaStore.Images.Media.DATE_TAKEN, p.time)
                    }
                }
                val newUri = resolver.insert(collection, values) ?: throw IllegalStateException("insert 실패")
                val input = resolver.openInputStream(Uri.parse(p.uriString))
                    ?: throw IllegalStateException("원본을 열 수 없습니다")
                input.use { ins ->
                    resolver.openOutputStream(newUri)?.use { out -> ins.copyTo(out, 64 * 1024) }
                        ?: throw IllegalStateException("대상 파일을 열 수 없습니다")
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    resolver.update(newUri, ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }, null, null)
                }
                ok++
                val _unused = base
            } catch (e: Exception) {
                failed++
            }
        }
        return OpsResult(ok, failed)
    }

    /** 이름 바꾸기 — [newNames] 는 확장자를 포함한 완성된 이름. */
    fun rename(photos: List<PhotoInfo>, newNames: List<String>): OpsResult {
        var ok = 0
        var failed = 0
        val need = ArrayList<Uri>()
        for ((i, p) in photos.withIndex()) {
            val name = newNames.getOrNull(i) ?: continue
            val uri = Uri.parse(p.uriString)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            }
            try {
                resolver.update(uri, values, null, null)
                ok++
            } catch (e: SecurityException) {
                need.add(uri)
            } catch (e: Exception) {
                failed++
            }
        }
        return OpsResult(ok, failed, need)
    }

    /** 폴더 안에서 겹치지 않는 이름. */
    private fun uniqueName(dir: String, name: String, used: MutableSet<String>): String {
        val (base, ext) = RenameRules.split(name)
        var candidate = name
        var n = 2
        while (!used.add(candidate.lowercase()) || exists(dir, candidate)) {
            candidate = "${base}_$n$ext"
            n++
            if (n > 999) break
        }
        return candidate
    }

    private fun exists(dir: String, name: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val collection = imagesCollection()
        val selection = MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " +
            MediaStore.MediaColumns.DISPLAY_NAME + "=?"
        return try {
            resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), selection, arrayOf(dir, name), null)
                ?.use { it.count > 0 } ?: false
        } catch (e: Exception) {
            false
        }
    }

    /** 새 앨범(폴더)을 만든다 — 파일이 없어도 폴더는 MediaStore 에 바로 생기지 않으므로 안내만 한다. */
    fun albumPathFor(name: String): String = normalizeFolder(name)

    /** 저장용 비트맵을 갤러리에 새 사진으로 넣는다(콜라주·GIF·회전 저장 등). */
    fun saveBitmap(
        bitmap: Bitmap,
        displayName: String,
        folder: String = "Pictures/JimiGallery/",
        mime: String = "image/jpeg",
        quality: Int = 94
    ): Uri? {
        val dir = normalizeFolder(folder)
        val collection = imagesCollection()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            put(MediaStore.Images.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
        }
        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (mime.equals("image/png", true)) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                }
                out.flush()
            } ?: return null
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        }
        return uri
    }

    /** GIF 바이트를 갤러리에 저장한다. */
    fun saveBytes(bytes: ByteArray, displayName: String, mime: String, folder: String = "Pictures/JimiGallery/"): Uri? {
        val dir = normalizeFolder(folder)
        val collection = imagesCollection()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            put(MediaStore.Images.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
        }
        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        }
        return uri
    }

    companion object {
        private val PUBLIC_TOPS = setOf(
            "DCIM", "Pictures", "Movies", "Download", "Downloads", "Documents",
            "Music", "Podcasts", "Ringtones", "Alarms", "Notifications", "Audiobooks", "Recordings"
        )
    }
}

/** 배경화면 설정·PDF 내보내기·인쇄 — v2.2.0. */
object PhotoExport {

    /** 사진을 배경화면으로. 성공하면 true. */
    fun setWallpaper(ctx: Context, p: PhotoInfo): Boolean {
        return try {
            val bmp = decode(ctx, Uri.parse(p.uriString), 3000) ?: return false
            val wm = WallpaperManager.getInstance(ctx)
            if (Build.VERSION.SDK_INT >= 24) {
                wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
            } else {
                @Suppress("DEPRECATION")
                wm.setBitmap(bmp)
            }
            bmp.recycle()
            true
        } catch (e: Exception) {
            false
        } catch (e: OutOfMemoryError) {
            false
        }
    }

    fun decode(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
            var sample = 1
            val longSide = max(bounds.outWidth, bounds.outHeight)
            while (longSide > 0 && longSide / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /**
     * 고른 사진을 한 장에 하나씩 담은 PDF 를 만든다(A4, 여백·비율 유지).
     * 저장 위치: `Documents/JimiGallery/이름.pdf`
     */
    fun savePdf(ctx: Context, photos: List<PhotoInfo>, baseName: String): Uri? {
        if (photos.isEmpty()) return null
        val doc = PdfDocument()
        var pageNo = 1
        val margin = 24f
        for (p in photos) {
            if (p.isVideo) continue
            val bmp = decode(ctx, Uri.parse(p.uriString), 1800) ?: continue
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PDF_W, PDF_H, pageNo++).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            val area = RectF(margin, margin, PDF_W - margin, PDF_H - margin)
            val scale = minOf(area.width() / bmp.width, area.height() / bmp.height)
            val w = bmp.width * scale
            val h = bmp.height * scale
            val left = area.left + (area.width() - w) / 2f
            val top = area.top + (area.height() - h) / 2f
            canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            bmp.recycle()
        }
        if (pageNo == 1) {
            doc.close()
            return null
        }
        val name = if (baseName.endsWith(".pdf", true)) baseName else "$baseName.pdf"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/JimiGallery/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val uri = ctx.contentResolver.insert(collection, values) ?: run {
            doc.close()
            return null
        }
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
                ?: throw IllegalStateException("PDF 파일을 열 수 없습니다")
        } catch (e: Exception) {
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            doc.close()
            return null
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ctx.contentResolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        }
        doc.close()
        return uri
    }

    /** 시스템 인쇄 창으로 사진을 인쇄한다. */
    fun print(activity: Activity, photos: List<PhotoInfo>, jobName: String) {
        val images = photos.filter { !it.isVideo }
        if (images.isEmpty()) return
        val manager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = PhotoPrintAdapter(activity, images)
        manager.print(jobName, adapter, PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setMinMargins(PrintAttributes.Margins(200, 200, 200, 200))
            .build())
    }

    private const val PDF_W = 595
    private const val PDF_H = 842

    /** 사진 한 장 = 한 쪽. */
    private class PhotoPrintAdapter(
        private val activity: Activity,
        private val photos: List<PhotoInfo>
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttrs: PrintAttributes?,
            newAttrs: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("사진 ${photos.size}장.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(photos.size)
                .build()
            callback?.onLayoutFinished(info, oldAttrs != newAttrs)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback?
        ) {
            val out = destination ?: return
            val doc = PdfDocument()
            try {
                var page = 1
                val margin = 20f
                for (p in photos) {
                    if (cancellationSignal?.isCanceled == true) break
                    val bmp = decode(activity, Uri.parse(p.uriString), 1600) ?: continue
                    val pageObj = doc.startPage(PdfDocument.PageInfo.Builder(PDF_W, PDF_H, page).create())
                    val canvas = pageObj.canvas
                    canvas.drawColor(Color.WHITE)
                    val area = RectF(margin, margin, PDF_W - margin, PDF_H - margin)
                    val scale = minOf(area.width() / bmp.width, area.height() / bmp.height)
                    val w = bmp.width * scale
                    val h = bmp.height * scale
                    val r = RectF(
                        area.left + (area.width() - w) / 2f,
                        area.top + (area.height() - h) / 2f,
                        area.left + (area.width() + w) / 2f,
                        area.top + (area.height() + h) / 2f
                    )
                    canvas.drawBitmap(bmp, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
                    doc.finishPage(pageObj)
                    bmp.recycle()
                    page++
                }
                FileOutputStream(out.fileDescriptor).use { fos -> doc.writeTo(fos) }
                if (cancellationSignal?.isCanceled == true) callback?.onWriteCancelled()
                else callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback?.onWriteFailed(e.message)
            } finally {
                runCatching { doc.close() }
                runCatching { out.close() }
            }
        }
    }

    /** 화면에 보여 줄 PDF 저장 안내. */
    fun pdfName(photos: List<PhotoInfo>): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.KOREA).format(java.util.Date())
        val base = if (photos.size == 1) {
            val (b, _) = RenameRules.split(photos[0].name)
            b.ifBlank { "사진" }
        } else "사진모음"
        return "${base}_$stamp"
    }

    fun sizeLabel(bytes: Long): String = TextUtil.formatBytes(bytes)
}
