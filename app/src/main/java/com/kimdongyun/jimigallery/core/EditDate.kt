package com.kimdongyun.jimigallery.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v2.2.3 — 편집해서 저장해도 **원본 촬영일**을 그대로 지키는 규칙.
 *
 * 예전에는 편집본을 저장할 때 파일이 새로 써지면서 EXIF 촬영일이 사라지고
 * `DATE_TAKEN` 이 비거나 `DATE_MODIFIED`(저장한 시각)만 남아, 사진이 '오늘'로 올라갔다.
 * 그래서 저장 전에 원본의 촬영일을 알아 두고(MediaStore `DATE_TAKEN` → EXIF 원본/디지털화/수정일 순),
 * 저장한 파일에 EXIF 와 MediaStore 두 곳 모두 다시 적는다.
 */
object EditDate {

    /** EXIF 날짜 형식(`yyyy:MM:dd HH:mm:ss`) — 기기 시간대 기준. */
    private const val EXIF_PATTERN = "yyyy:MM:dd HH:mm:ss"

    private fun formatter(): SimpleDateFormat =
        SimpleDateFormat(EXIF_PATTERN, Locale.US).apply { isLenient = false }

    /** EXIF 날짜 문자열을 ms 로. 비었거나 형식이 다르면 0. */
    fun parseExif(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        return try {
            formatter().parse(text.trim())?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    /** 파일에 새길 EXIF 날짜 문자열. 시각이 없으면 null(아무것도 쓰지 않는다). */
    fun formatExif(ms: Long): String? =
        if (ms <= 0) null else formatter().format(Date(ms))

    /**
     * 편집본에 남길 촬영일(ms). 우선순위:
     * MediaStore `DATE_TAKEN` → EXIF 원본 촬영일 → EXIF 디지털화일 → EXIF 수정일 → 화면이 넘겨준 값.
     * 모두 없으면 0 — 이때는 저장한 시각을 그대로 쓰지 않고 부르는 쪽이 원본 수정일을 지킨다.
     */
    fun shotAt(
        dateTaken: Long,
        exifOriginal: String?,
        exifDigitized: String?,
        exifDateTime: String?,
        fallback: Long = 0L
    ): Long {
        if (dateTaken > 0) return dateTaken
        parseExif(exifOriginal).let { if (it > 0) return it }
        parseExif(exifDigitized).let { if (it > 0) return it }
        parseExif(exifDateTime).let { if (it > 0) return it }
        return if (fallback > 0) fallback else 0L
    }

    /**
     * MediaStore `DATE_MODIFIED`(초)로 쓸 값 — 원본의 수정 시각을 그대로 지킨다.
     * 원본 수정 시각을 모를 때만 지금 시각을 쓴다.
     */
    fun modifiedSeconds(originalModifiedMs: Long, nowMs: Long): Long {
        val ms = if (originalModifiedMs > 0) originalModifiedMs else nowMs
        return ms / 1000L
    }

    /**
     * 저장 파일의 MediaStore 값 — 촬영일과 원본 수정일을 함께 돌려준다.
     * 촬영일을 모르면 `DATE_TAKEN` 은 넣지 않는다(0 을 넣어 지우지 않는다).
     */
    fun storeValues(shotAtMs: Long, originalModifiedMs: Long, nowMs: Long): Map<String, Long> {
        val values = LinkedHashMap<String, Long>()
        if (shotAtMs > 0) values["taken"] = shotAtMs
        values["modified"] = modifiedSeconds(originalModifiedMs, nowMs)
        return values
    }
}
