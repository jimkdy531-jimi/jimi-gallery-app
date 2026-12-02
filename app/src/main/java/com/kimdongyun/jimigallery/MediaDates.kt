package com.kimdongyun.jimigallery

import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.kimdongyun.jimigallery.core.EditDate
import com.kimdongyun.jimigallery.core.SavedFileDates
import java.io.File

/**
 * v2.2.4 — 편집해서 저장한 사진이 '오늘' 사진으로 올라가지 않게 원본 날짜를 지키는 일.
 *
 * ## 왜 v2.2.3 으로는 안 됐나 (원인)
 * 안드로이드 11+ 의 MediaProvider 는 앱이 보낸 `DATE_TAKEN`·`DATE_MODIFIED` 갱신을
 * **받아 주지 않는다**(`sMutableColumns` 에 없는 열은 "Ignoring mutation of …" 로 버린다).
 * 그 값들은 '파일에서 다시 읽어 채우는 값'이기 때문이다. 버리는 대신 그 자리에서
 * 파일을 다시 스캔하므로, 결국 사진 목록의 날짜는 **파일 자신의 EXIF 와 수정 시각(mtime)** 이 정한다.
 * v2.2.3 은 촬영일이 없는 사진에는 아무것도 새기지 않았고(`shotAt == 0`), 파일을 새로 썼으니
 * mtime 은 '지금' → 목록의 `DATE_MODIFIED` 도 '지금' → `DATE_TAKEN` 도 비어 최신순 맨 위로 올라갔다.
 *
 * ## 그래서 이렇게 고친다
 * 1. 저장할 때 **파일 EXIF 에 원본 날짜를 새긴다** — 촬영일이 없던 사진은 원본 수정일을 촬영일로 승계.
 * 2. **파일 수정 시각을 원본으로 되돌린다**(mtime) — EXIF 가 없는 형식(스크린샷 PNG 등)도 날짜가 남는다.
 * 3. MediaStore 에 한 번 더 원본 값을 보낸다 — 안드로이드 10 이하에서는 이 값이 그대로 들어가고,
 *    11+ 에서는 값은 무시되지만 **파일을 다시 스캔하게 만드는 신호**가 된다.
 * 4. 스캔이 끝난 뒤 값을 되읽어 **정말 원본 날짜로 남았는지 확인**하고, 아니면 몇 번 더 새긴다.
 */
class MediaDates(private val ctx: Context) {

    /** 원본 사진의 날짜 정보. */
    data class Origin(
        /** 촬영일(MediaStore `DATE_TAKEN` → EXIF). 없으면 0. */
        val shotMs: Long,
        /** MediaStore 가 알려 준 수정일(ms). 없으면 0. */
        val modifiedMs: Long,
        /** 파일 자체의 수정 시각(ms). 없으면 0. */
        val fileMs: Long,
        /** 실제 파일 경로. 알 수 없으면 null(SD 카드 등). */
        val path: String?,
        /** 저장본에 새길 날짜(촬영일 → 원본 수정일 → 파일 시각 → 화면이 넘긴 값). */
        val anchorMs: Long
    )

    /** 원본 사진의 EXIF·MediaStore·파일 시각을 읽는다. 저장하기 **전에** 불러야 한다. */
    fun read(u: Uri, name: String?, relPath: String?, fallbackTaken: Long): Origin {
        var taken = 0L
        var modified = 0L
        var volume: String? = null
        var rel = relPath ?: ""
        var display = name ?: ""
        try {
            val cols = mutableListOf(
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_MODIFIED,
                MediaStore.Images.Media.DISPLAY_NAME
            )
            if (Build.VERSION.SDK_INT >= 29) {
                cols.add(MediaStore.Images.Media.RELATIVE_PATH)
                cols.add(MediaStore.MediaColumns.VOLUME_NAME)
            } else {
                @Suppress("DEPRECATION")
                cols.add(MediaStore.Images.Media.DATA)
            }
            ctx.contentResolver.query(u, cols.toTypedArray(), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    taken = c.getLong(0)
                    modified = c.getLong(1) * 1000L
                    display = c.getString(2) ?: display
                    if (Build.VERSION.SDK_INT >= 29) {
                        val relIndex = c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                        val volIndex = c.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                        if (relIndex >= 0) c.getString(relIndex)?.let { rel = it }
                        if (volIndex >= 0) volume = c.getString(volIndex)
                    } else {
                        @Suppress("DEPRECATION")
                        val dataIndex = c.getColumnIndex(MediaStore.Images.Media.DATA)
                        if (dataIndex >= 0) {
                            val data = c.getString(dataIndex)
                            if (!data.isNullOrBlank()) {
                                rel = data.substringBeforeLast('/', "").substringAfterLast('/')
                                display = data.substringAfterLast('/')
                                volume = null
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // MediaStore 에 없는 사진(다른 앱이 준 파일 등)은 EXIF·파일 시각만 본다.
        }

        var path: String? = null
        try {
            path = SavedFileDates.pathFor(
                Environment.getExternalStorageDirectory().absolutePath, volume, rel, display
            )
        } catch (e: Exception) {
            path = null
        }
        // 경로를 만들었어도 실제로 그 파일이 없으면 쓰지 않는다.
        val fileMs = if (path != null && File(path).exists()) SavedFileDates.modifiedOf(path) else 0L
        if (fileMs == 0L) path = null

        var original: String? = null
        var digitized: String? = null
        var dateTime: String? = null
        try {
            ctx.contentResolver.openInputStream(u)?.use { input ->
                val exif = ExifInterface(input)
                original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                digitized = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME)
            }
        } catch (e: Exception) {
            // EXIF 가 없는 사진(PNG·스크린샷 등)도 있다.
        }

        val shot = EditDate.shotAt(taken, original, digitized, dateTime, fallbackTaken)
        val anchor = EditDate.anchor(shot, modified, fallbackTaken, fileMs)
        return Origin(shotMs = shot, modifiedMs = modified, fileMs = fileMs, path = path, anchorMs = anchor)
    }

    /**
     * 파일에 원본 날짜를 새긴다 — EXIF 촬영일 + 파일 수정 시각.
     * MediaStore 값은 건드리지 않는다([stamp] 가 이어서 처리한다).
     */
    fun writeFileDates(u: Uri, anchorMs: Long, path: String?) {
        if (anchorMs <= 0) return
        writeExif(u, anchorMs)
        if (path != null) SavedFileDates.setModified(path, anchorMs)
    }

    /** 사진 파일에 EXIF 촬영일만 새긴다(사본의 '발행 전'처럼 경로를 아직 모를 때). */
    fun writeExifDate(u: Uri, anchorMs: Long) {
        if (anchorMs <= 0) return
        writeExif(u, anchorMs)
    }

    /**
     * 저장한 사진이 원본 날짜를 지키게 만들고, 지켰는지 확인한다.
     *
     * @param writeExif 첫 시도에서 EXIF 촬영일도 새길지. 사본은 발행 전에 이미 새겼으므로 false.
     *        (파일 수정 시각은 사본 발행 뒤에만 되돌릴 수 있어 늘 새긴다.)
     * @return 원본 날짜가 실제로 남았으면 true. 지킬 날짜가 없어도 true.
     */
    fun stamp(u: Uri, anchorMs: Long, path: String?, writeExif: Boolean = true, attempts: Int = 3): Boolean {
        if (anchorMs <= 0) return true
        for (i in 0 until attempts) {
            if (i > 0) {
                // 앞선 시도가 반영되지 않았다 — 그 사이 스캔이 덮어썼을 수 있으니 다시 새기고 스캔을 건다.
                rescan(path)
                try {
                    Thread.sleep(90)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            if (writeExif || i > 0) writeExif(u, anchorMs)
            if (path != null) SavedFileDates.setModified(path, anchorMs)
            nudge(u, anchorMs)
            if (kept(u, anchorMs)) return true
        }
        return false
    }

    /** 이 사진의 지금 파일 경로. 알 수 없으면 null. */
    fun pathOf(u: Uri): String? {
        var volume: String? = null
        var rel = ""
        var display = ""
        try {
            val cols = if (Build.VERSION.SDK_INT >= 29) {
                arrayOf(
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.RELATIVE_PATH,
                    MediaStore.MediaColumns.VOLUME_NAME
                )
            } else {
                @Suppress("DEPRECATION")
                arrayOf(MediaStore.Images.Media.DATA)
            }
            ctx.contentResolver.query(u, cols, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        display = c.getString(0) ?: ""
                        rel = c.getString(1) ?: ""
                        volume = c.getString(2)
                    } else {
                        @Suppress("DEPRECATION")
                        val data = c.getString(0)

                        if (!data.isNullOrBlank()) {
                            rel = data.substringBeforeLast('/', "").substringAfterLast('/')
                            display = data.substringAfterLast('/')
                        }
                    }
                }
            }
        } catch (e: Exception) {
            return null
        }
        val path = SavedFileDates.pathFor(
            Environment.getExternalStorageDirectory().absolutePath, volume, rel, display
        ) ?: return null
        return if (File(path).exists()) path else null
    }

    /** 사진 목록(MediaStore)이 지금 이 사진을 어떤 날짜로 알고 있는가 — 촬영일, 없으면 수정일(ms). */
    fun knownDate(u: Uri): Long {
        var taken = 0L
        var modified = 0L
        try {
            ctx.contentResolver.query(
                u,
                arrayOf(MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_MODIFIED),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    taken = c.getLong(0)
                    modified = c.getLong(1) * 1000L
                }
            }
        } catch (e: Exception) {
            return 0L
        }
        return if (taken > 0) taken else modified
    }

    /** 원본 날짜가 남았는가. */
    fun kept(u: Uri, anchorMs: Long): Boolean = EditDate.keeps(anchorMs, knownDate(u))

    private fun writeExif(u: Uri, anchorMs: Long) {
        val text = EditDate.formatExif(anchorMs) ?: return
        try {
            ctx.contentResolver.openFileDescriptor(u, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
                exif.setAttribute(ExifInterface.TAG_DATETIME, text)
                exif.saveAttributes()
            }
        } catch (e: Exception) {
            // EXIF 를 쓸 수 없는 형식·기기면 파일 수정 시각과 MediaStore 값으로 지킨다.
        } catch (e: OutOfMemoryError) {
            // 아주 큰 사진에서 EXIF 저장이 메모리를 못 잡으면 건너뛴다.
        }
    }

    /**
     * MediaStore 에 원본 날짜를 보낸다.
     * 안드로이드 11+ 는 이 값을 받지 않고 **파일을 다시 스캔**한다(그 스캔이 EXIF·mtime 을 읽는다).
     * 안드로이드 10 이하는 보낸 값을 그대로 저장한다.
     */
    private fun nudge(u: Uri, anchorMs: Long) {
        val values = ContentValues()
        values.put(MediaStore.Images.Media.DATE_TAKEN, anchorMs)
        values.put(MediaStore.Images.Media.DATE_MODIFIED, anchorMs / 1000L)
        try {
            ctx.contentResolver.update(u, values, null, null)
        } catch (e: Exception) {
            // 쓰기 권한이 없는 사진이면 조용히 넘어간다.
        }
    }

    /** 파일을 다시 스캔하게 한다(안드로이드 11+ 에서 값 갱신이 무시될 때의 마지막 수단). */
    private fun rescan(path: String?) {
        if (path == null) return
        try {
            MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
        } catch (e: Exception) {
            // 스캔을 요청할 수 없는 기기·경로면 넘어간다.
        }
    }
}
