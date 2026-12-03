package com.kimdongyun.jimigallery

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.kimdongyun.jimigallery.core.EditDate
import com.kimdongyun.jimigallery.core.SavedFileDates
import java.io.File

/**
 * v2.2.5 — 편집해서 저장한 사진이 '오늘' 사진으로 올라가지 않게 원본 날짜를 지키는 일.
 *
 * ## 왜 v2.2.4 로는 안 됐나 (원인)
 * 안드로이드 11+ 의 MediaProvider 는 앱이 보낸 `DATE_TAKEN`·`DATE_MODIFIED` 갱신을
 * **받아 주지 않는다**(그 값들은 '파일에서 다시 읽어 채우는 값'이라 버린다). 버리는 대신
 * 그 자리에서 파일을 다시 읽으므로, 사진 목록의 날짜는 **파일 자신의 EXIF 촬영일**이 정한다.
 * v2.2.4 는 저장한 **뒤에** `openFileDescriptor(u, "rw")` 로 EXIF 를 새겼는데, 삼성 갤럭시
 * (Android 14/15)의 FUSE MediaProvider 에서는 이 쓰기가 조용히 실패했다. 그래서 EXIF 가 없는
 * 파일이 스캔되어 '오늘' 로 올라갔다.
 *
 * ## v2.2.5 의 방식
 * 1. 편집본은 **앱 안 임시 파일**에 먼저 쓰고, 그 일반 파일 경로에 EXIF 촬영일을 새긴 뒤
 *    **다시 읽어 확인**한다([com.kimdongyun.jimigallery.core.EditSaveFiles]).
 * 2. 확인된 바이트를 그대로 MediaStore 로 복사한다 — 목록이 처음 읽는 순간부터 날짜가 맞다.
 * 3. 그래도 **파일 수정 시각(mtime)** 을 원본으로 되돌리고, 목록에 원본 값을 한 번 더 보내
 *    (안드로이드 11+ 는 값 대신 재스캔 신호로 받는다) **정말 그 날짜로 남았는지 되읽어 확인**한다.
 *    아니면 다시 새기고 스캔을 걸어 몇 번 더 시도한다.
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

    /**
     * 저장한 사진의 날짜가 어디까지 남았는지.
     *
     * @param storeOk 사진 목록(MediaStore)이 원본 날짜로 알고 있다 — 갤러리 정렬이 바로 맞다.
     * @param fileOk 저장한 **파일 자체**에 원본 날짜가 박혀 있다 — 목록이 다시 읽으면 바로 맞는다.
     */
    data class Stamp(val storeOk: Boolean, val fileOk: Boolean) {
        /** 둘 중 하나라도 맞으면 날짜를 지킨 것이다(파일이 진짜이므로 다른 앱도 같은 날짜로 본다). */
        val kept: Boolean get() = storeOk || fileOk

        companion object {
            val KEPT = Stamp(storeOk = true, fileOk = true)
        }
    }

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

        val exif = readExif(u)
        val shot = EditDate.shotAt(taken, exif[0], exif[1], exif[2], fallbackTaken)
        val anchor = EditDate.anchor(shot, modified, fallbackTaken, fileMs)
        return Origin(shotMs = shot, modifiedMs = modified, fileMs = fileMs, path = path, anchorMs = anchor)
    }

    /**
     * 저장한 사진이 원본 날짜를 지키게 만들고, 지켰는지 확인한다.
     *
     * @param writeExif 첫 시도에서 사진 목록의 FD 로 EXIF 도 새길지. v2.2.5 부터는 저장 전에
     *        파일 바이트에 이미 새겨 두므로 기본값은 false — FD 쓰기가 실패하는 기기에서 파일을
     *        건드리지 않는다(바이트에 이미 들어 있으므로 소용도 없다).
     * @return 목록·파일 각각의 결과. 지킬 날짜가 없으면 [Stamp.KEPT].
     */
    fun stamp(
        u: Uri,
        anchorMs: Long,
        path: String?,
        writeExif: Boolean = false,
        attempts: Int = 3
    ): Stamp {
        if (anchorMs <= 0) return Stamp.KEPT
        var last = Stamp(storeOk = false, fileOk = false)
        for (i in 0 until attempts) {
            if (i > 0) {
                // 앞선 시도가 반영되지 않았다 — 그 사이 스캔이 덮어썼을 수 있으니 다시 새기고 스캔을 건다.
                rescan(path)
                sleep(120)
            }
            if (writeExif || (i > 0 && !last.fileOk)) writeExif(u, anchorMs)
            if (path != null) SavedFileDates.setModified(path, anchorMs)
            nudge(u, anchorMs)
            last = awaited(u, anchorMs)
            if (last.kept) return last
        }
        // v2.2.6 — 지켜졌다고 본 뒤에도 기기의 스캔이 늦게 돌아 값을 바꿀 수 있다.
        // 쓰기 직후의 0.5초 판정만 믿지 않고 잠깐 더 지켜본 뒤, 어긋났으면 다시 새긴다.
        if (last.kept && drifted(u, anchorMs)) {
            if (path != null) SavedFileDates.setModified(path, anchorMs)
            nudge(u, anchorMs)
            last = awaited(u, anchorMs)
        }
        return last
    }

    /** 지켜졌다고 본 날짜가 잠깐 뒤에 바뀌었는가(늦게 도는 기기 스캔 대비). */
    private fun drifted(u: Uri, anchorMs: Long): Boolean {
        sleep(SETTLE_MS)
        return !EditDate.keeps(anchorMs, knownDate(u))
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

    /** 사진 줄의 `DATE_ADDED`(초). 이 사진이 언제 목록에 들어왔는지 — id 재사용을 가리는 표다. */
    fun dateAddedSec(u: Uri): Long {
        return try {
            ctx.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.DATE_ADDED), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                ?: 0L
        } catch (e: Exception) {
            0L
        }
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

    /** 사진 **파일 자체**에 박힌 촬영일(ms). EXIF 가 없는 형식이면 0. */
    fun fileDate(u: Uri): Long {
        val exif = readExif(u)
        return EditDate.shotAt(0L, exif[0], exif[1], exif[2])
    }

    /** 사진 목록이 원본 날짜로 알고 있는가. */
    fun storeKept(u: Uri, anchorMs: Long): Boolean = EditDate.keeps(anchorMs, knownDate(u))

    /** 파일 자체에 원본 날짜가 박혀 있는가. */
    fun fileKept(u: Uri, anchorMs: Long): Boolean = EditDate.keeps(anchorMs, fileDate(u))

    /** 목록이든 파일이든 원본 날짜가 남았는가. */
    fun kept(u: Uri, anchorMs: Long): Boolean =
        anchorMs <= 0 || storeKept(u, anchorMs) || fileKept(u, anchorMs)

    /**
     * 목록·파일을 한 번 읽어 지금 상태를 본다. 목록이 파일을 다시 읽는 데 잠깐 걸리므로
     * 아직이면 조금 기다렸다가 몇 번 더 본다(0.5초 안).
     */
    private fun awaited(u: Uri, anchorMs: Long, tries: Int = 5): Stamp {
        var state = read(u, anchorMs)
        if (state.kept) return state
        for (i in 0 until tries) {
            sleep(100)
            state = read(u, anchorMs)
            if (state.kept) return state
        }
        return state
    }

    private fun read(u: Uri, anchorMs: Long): Stamp {
        // 목록이 이미 맞으면 파일까지 다시 읽지 않는다(큰 사진의 EXIF 를 여러 번 읽지 않게).
        if (EditDate.keeps(anchorMs, knownDate(u))) return Stamp(storeOk = true, fileOk = true)
        return Stamp(storeOk = false, fileOk = EditDate.keeps(anchorMs, fileDate(u)))
    }

    private fun readExif(u: Uri): Array<String?> =
        try {
            ctx.contentResolver.openInputStream(u)?.use { input ->
                val exif = ExifInterface(input)
                arrayOf(
                    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
                    exif.getAttribute(ExifInterface.TAG_DATETIME)
                )
            } ?: arrayOfNulls(3)
        } catch (e: Exception) {
            arrayOfNulls(3)
        } catch (e: OutOfMemoryError) {
            arrayOfNulls(3)
        }

    /** 사진 목록의 FD 로 EXIF 를 새기는 마지막 수단(바이트에 못 새겼을 때만). */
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
            // EXIF 를 쓸 수 없는 형식·기기면 파일 수정 시각과 목록 값으로 지킨다.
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

    /** 파일을 다시 스캔하게 한다(안드로이드 11+ 에서 값 갱신이 무시될 때의 확실한 수단). */
    private fun rescan(path: String?) {
        if (path == null) return
        try {
            MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
        } catch (e: Exception) {
            // 스캔을 요청할 수 없는 기기·경로면 넘어간다.
        }
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        /** 지켜졌다고 본 뒤 값을 다시 확인하기까지 기다리는 시간(ms). */
        private const val SETTLE_MS = 400L
    }
}
