package com.kimdongyun.jimigallery.core

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * v2.2.5 — 편집본을 저장할 때 **파일 바이트에 원본 날짜를 먼저 박고** 그대로 복사하는 일.
 *
 * ## 왜 이렇게 하나
 * 안드로이드 11+ 의 사진 목록(MediaProvider)은 앱이 `MediaStore` 로 보낸 촬영일 값을 받아 주지 않고
 * **파일을 다시 읽어** 날짜를 채운다. 그런데 예전(v2.2.4)에는 저장한 파일에 EXIF 를 **나중에**
 * `contentResolver.openFileDescriptor(u, "rw")` 로 새겼고, 삼성 갤럭시(Android 14/15)의 FUSE
 * MediaProvider 에서는 이 쓰기가 조용히 실패했다. 결국 EXIF 없는 파일이 스캔되어 '오늘' 사진이 됐다.
 *
 * 그래서 순서를 뒤집는다.
 * 1. 앱 안 임시 파일(cacheDir)에 JPEG 를 쓴다 — 앱 전용 파일이라 FUSE 제약이 없다.
 * 2. 그 **일반 파일 경로**에 EXIF 촬영일을 새기고, 정말 들어갔는지 **다시 읽어 확인**한다.
 * 3. 확인된 바이트를 그대로 MediaStore 로 복사한다 — 사진 목록이 처음 읽는 순간부터 날짜가 맞다.
 *
 * EXIF 를 쓰는 데는 `androidx.exifinterface` 를 쓴다. 플랫폼 `android.media.ExifInterface` 는
 * FD 기반 저장이 기기마다 조용히 실패해 원인을 알 수 없지만, 이 구현은 파일 경로로 바로 쓰고
 * 실패하면 예외를 던져 확인할 수 있다.
 */
object EditSaveFiles {

    /** 저장용 임시 파일 이름(앱 cacheDir 안). */
    const val TEMP_NAME = "edit_save_tmp.jpg"

    /** EXIF 로 새길 수 있는지 확인할 때 쓰는 태그들. */
    private val DATE_TAGS = listOf(
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_DATETIME
    )

    /**
     * [file] 의 EXIF 에 [anchorMs] 를 촬영일로 새기고, 새겨졌는지 다시 읽어 확인한다.
     *
     * @return 촬영일이 실제로 들어갔으면 true. 쓸 날짜가 없거나(0), EXIF 를 쓸 수 없는 형식이면 false.
     */
    fun writeDate(file: File?, anchorMs: Long): Boolean {
        if (file == null || anchorMs <= 0) return false
        if (!file.exists() || file.length() <= 0L) return false
        val text = EditDate.formatExif(anchorMs) ?: return false
        return try {
            val exif = ExifInterface(file.absolutePath)
            for (tag in DATE_TAGS) exif.setAttribute(tag, text)
            exif.saveAttributes()
            // 기록 직후 재읽기 — 여기서 확인되지 않으면 복사해 봐야 소용없다.
            keepsDate(file, anchorMs)
        } catch (e: IOException) {
            false
        } catch (e: Exception) {
            false
        } catch (e: OutOfMemoryError) {
            false
        }
    }

    /** [file] 에 박혀 있는 촬영일(ms). 없으면 0. */
    fun readDate(file: File?): Long {
        if (file == null || !file.exists() || file.length() <= 0L) return 0L
        return try {
            val exif = ExifInterface(file.absolutePath)
            EditDate.shotAt(
                0L,
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
                exif.getAttribute(ExifInterface.TAG_DATETIME)
            )
        } catch (e: IOException) {
            0L
        } catch (e: Exception) {
            0L
        } catch (e: OutOfMemoryError) {
            0L
        }
    }

    /** [file] 의 촬영일이 [anchorMs] 와 같은 날짜인지(2초 오차). */
    fun keepsDate(file: File?, anchorMs: Long): Boolean =
        EditDate.keeps(anchorMs, readDate(file))

    /** [file] 의 바이트를 **그대로** [out] 으로 복사한다(EXIF 포함). 복사한 바이트 수. */
    fun copyBytes(file: File, out: OutputStream): Long {
        var total = 0L
        file.inputStream().use { input -> total = copyStream(input, out) }
        out.flush()
        return total
    }

    /** 입력 스트림을 끝까지 [out] 으로 복사한다. 복사한 바이트 수. */
    fun copyStream(input: InputStream, out: OutputStream, bufferSize: Int = 64 * 1024): Long {
        val buf = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return total
    }
}
