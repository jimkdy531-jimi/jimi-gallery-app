package com.kimdongyun.jimigallery.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object TextUtil {

    private val KST: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.KOREA, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.KOREA, "%.1f MB", mb)
        return String.format(Locale.KOREA, "%.2f GB", mb / 1024.0)
    }

    fun formatDate(millis: Long, pattern: String = "yyyy.MM.dd HH:mm"): String {
        if (millis <= 0) return "날짜 없음"
        val f = SimpleDateFormat(pattern, Locale.KOREA)
        f.timeZone = KST
        return f.format(Date(millis))
    }

    /** "2026년 11월 20일 (금)" 형태 — 날짜별 묶음 제목. */
    fun dayLabel(millis: Long): String {
        if (millis <= 0) return "날짜 없음"
        val c = Calendar.getInstance(KST).apply { timeInMillis = millis }
        val dayOfWeek = when (c.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> "일"
            Calendar.MONDAY -> "월"
            Calendar.TUESDAY -> "화"
            Calendar.WEDNESDAY -> "수"
            Calendar.THURSDAY -> "목"
            Calendar.FRIDAY -> "금"
            else -> "토"
        }
        return String.format(Locale.KOREA, "%d년 %d월 %d일 (%s)",
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), dayOfWeek)
    }

    fun dayKey(millis: Long): String {
        if (millis <= 0) return "0"
        val f = SimpleDateFormat("yyyyMMdd", Locale.KOREA)
        f.timeZone = KST
        return f.format(Date(millis))
    }

    /** 파일 이름에 쓸 수 없게 만드는 문자 제거. */
    fun sanitizeFileName(name: String, fallback: String = "photo"): String {
        val cleaned = name
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .trim()
            .trim('.', ' ')
        val limited = if (cleaned.length > 120) cleaned.takeLast(120) else cleaned
        return limited.ifBlank { fallback }
    }

    /** 같은 이름이 이미 있으면 "이름 (2).jpg" 로 만든다. */
    fun uniqueName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while ("$base ($n)$ext" in taken) n++
        return "$base ($n)$ext"
    }

    fun shortFolderPath(relPath: String): String {
        val p = relPath.trim('/')
        return if (p.isEmpty()) "기타" else p.substringBeforeLast('/', p)
    }
}
