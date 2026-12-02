package com.kimdongyun.jimigallery.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v2.2.3 — 편집해서 저장해도 **원본 촬영일**을 그대로 지키는 규칙.
 * v2.2.4 — 촬영일이 없던 사진도 **원본 수정일을 촬영일로 승계**해 지킨다.
 *
 * 예전에는 편집본을 저장할 때 파일이 새로 써지면서 EXIF 촬영일이 사라지고
 * `DATE_TAKEN` 이 비거나 `DATE_MODIFIED`(저장한 시각)만 남아, 사진이 '오늘'로 올라갔다.
 * 그래서 저장 전에 원본의 촬영일을 알아 두고(MediaStore `DATE_TAKEN` → EXIF 원본/디지털화/수정일 순),
 * 저장한 파일에 EXIF 와 MediaStore 두 곳 모두 다시 적는다.
 */
object EditDate {

    /** EXIF 날짜 형식(`yyyy:MM:dd HH:mm:ss`) — 기기 시간대 기준. */
    private const val EXIF_PATTERN = "yyyy:MM:dd HH:mm:ss"

    /** 저장한 값이 원본 날짜를 지켰다고 볼 수 있는 오차(2초). */
    const val KEEP_TOLERANCE_MS = 2_000L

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
     * v2.2.4 — 저장본에 **반드시** 새길 날짜(ms).
     *
     * 촬영일이 없는 사진(카톡으로 받은 사진·옛 스캔·스크린샷)도 원본에는 '목록에 보이던 날짜'가 있다
     * (MediaStore 수정일). 그 날짜를 촬영일로 승계해 두어야, 저장하며 파일 시각이 오늘로 바뀌어도
     * 사진이 원래 자리에 남는다.
     *
     * 우선순위: 촬영일 → 원본 수정일(MediaStore) → 화면이 넘겨준 날짜(목록에 보이던 날짜) → 파일 수정 시각.
     * 어느 것도 없으면 0.
     */
    fun anchor(
        shotMs: Long,
        originalModifiedMs: Long,
        fallbackMs: Long = 0L,
        fileModifiedMs: Long = 0L
    ): Long {
        if (shotMs > 0) return shotMs
        if (originalModifiedMs > 0) return originalModifiedMs
        if (fallbackMs > 0) return fallbackMs
        if (fileModifiedMs > 0) return fileModifiedMs
        return 0L
    }

    /**
     * v2.2.4 — 저장한 뒤 MediaStore 가 돌려준 날짜가 원본 날짜를 지켰는가.
     * 값이 비었거나(0) 오차가 [toleranceMs] 보다 크면 지키지 못한 것이다.
     */
    fun keeps(anchorMs: Long, reportedMs: Long, toleranceMs: Long = KEEP_TOLERANCE_MS): Boolean {
        if (anchorMs <= 0) return true
        if (reportedMs <= 0) return false
        val gap = reportedMs - anchorMs
        return (if (gap < 0) -gap else gap) <= toleranceMs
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
     * v2.2.4 부터는 촬영일이 없어도 [anchor] 로 승계한 날짜를 `taken` 에 넣는다.
     */
    fun storeValues(shotAtMs: Long, originalModifiedMs: Long, nowMs: Long): Map<String, Long> {
        val values = LinkedHashMap<String, Long>()
        if (shotAtMs > 0) values["taken"] = shotAtMs
        values["modified"] = modifiedSeconds(originalModifiedMs, nowMs)
        return values
    }

    /** 화면에 보여 줄 짧은 날짜(`2016.11.15`). 0 이면 빈 문자열. */
    fun shortLabel(ms: Long): String =
        if (ms <= 0) "" else SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).format(Date(ms))
}
