package com.kimdongyun.jimigallery.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 사진 탭에서 묶는 단위 — 하루 / 한 달 / 한 해. */
enum class ViewMode(val label: String, val short: String) {
    DAY("날짜별", "일"),
    MONTH("월별", "월"),
    YEAR("연도별", "연");

    fun next(): ViewMode = when (this) {
        DAY -> MONTH
        MONTH -> YEAR
        YEAR -> DAY
    }
}

/** 그리드에 한 덩어리로 그릴 사진 묶음. */
data class MediaGroup(val key: String, val title: String, val photos: List<PhotoInfo>)

/**
 * 사진 목록을 날짜 단위로 묶고 머리글을 만든다.
 *
 * - 하루 보기: `오늘`, `어제`, 그 밖에는 `2026년 11월 24일 (화)`
 * - 월 보기: `이번 달`, 그 밖에는 `2026년 11월`
 * - 연도 보기: `올해`, 그 밖에는 `2026년`
 *
 * 시각 계산은 모두 한국 시간(Asia/Seoul) 기준이고, [now] 를 넘겨 테스트할 수 있다.
 */
object MediaGrouping {

    val KST: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun groups(
        list: List<PhotoInfo>,
        mode: ViewMode,
        now: Long = System.currentTimeMillis(),
        tz: TimeZone = KST,
        order: PhotoOrder = PhotoOrder.NEWEST
    ): List<MediaGroup> {
        if (list.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<String, MutableList<PhotoInfo>>()
        // v2.2.0: 최신순·오래된순·이름순·크기순을 묶음 안에서도 지킨다.
        for (p in order.apply(list)) {
            val key = keyOf(p.time, mode, tz)
            buckets.getOrPut(key) { ArrayList() }.add(p)
        }
        val byDate = buckets.entries.sortedBy { it.key }
        val ordered = if (order.groupAscending()) byDate else byDate.reversed()
        return ordered.map { (key, photos) ->
            MediaGroup(key, titleOf(photos.first().time, mode, now, tz), photos)
        }
    }

    /** 묶음 정렬에 쓰는 키. 문자열 비교만으로 최신이 앞에 오도록 만든다. */
    fun keyOf(millis: Long, mode: ViewMode, tz: TimeZone = KST): String {
        if (millis <= 0) return "00000000"
        val c = Calendar.getInstance(tz).apply { timeInMillis = millis }
        val y = c.get(Calendar.YEAR)
        val m = c.get(Calendar.MONTH) + 1
        val d = c.get(Calendar.DAY_OF_MONTH)
        return when (mode) {
            ViewMode.DAY -> String.format(Locale.ROOT, "%04d%02d%02d", y, m, d)
            ViewMode.MONTH -> String.format(Locale.ROOT, "%04d%02d00", y, m)
            ViewMode.YEAR -> String.format(Locale.ROOT, "%04d0000", y)
        }
    }

    /** 묶음 머리글. */
    fun titleOf(millis: Long, mode: ViewMode, now: Long = System.currentTimeMillis(), tz: TimeZone = KST): String {
        if (millis <= 0) return if (mode == ViewMode.YEAR) "날짜 없음" else "날짜 없음"
        val c = Calendar.getInstance(tz).apply { timeInMillis = millis }
        val n = Calendar.getInstance(tz).apply { timeInMillis = now }
        val y = c.get(Calendar.YEAR)
        val m = c.get(Calendar.MONTH) + 1
        val d = c.get(Calendar.DAY_OF_MONTH)
        val sameYear = y == n.get(Calendar.YEAR)
        return when (mode) {
            ViewMode.DAY -> {
                // '오늘'·'어제'는 초 단위가 아니라 달력 날짜 차이로 판정한다(자정 경계).
                val dayDiff = dayNumber(c) - dayNumber(n)
                when {
                    dayDiff == 0L -> "오늘"
                    dayDiff == -1L -> "어제"
                    sameYear -> String.format(Locale.KOREA, "%d월 %d일 (%s)", m, d, weekName(c))
                    else -> String.format(Locale.KOREA, "%d년 %d월 %d일 (%s)", y, m, d, weekName(c))
                }
            }
            ViewMode.MONTH -> when {
                sameYear && m == n.get(Calendar.MONTH) + 1 -> "이번 달"
                sameYear -> String.format(Locale.KOREA, "%d월", m)
                else -> String.format(Locale.KOREA, "%d년 %d월", y, m)
            }
            ViewMode.YEAR -> if (sameYear) "올해" else String.format(Locale.KOREA, "%d년", y)
        }
    }

    /** 묶음 머리글 아래에 붙는 장수·용량 요약. */
    fun summary(photos: List<PhotoInfo>): String {
        val bytes = photos.sumOf { it.size }
        return "${photos.size}장 · ${TextUtil.formatBytes(bytes)}"
    }

    /** 앨범 카드의 부제 — 최근 사진 날짜. */
    fun recentLine(photos: List<PhotoInfo>, now: Long = System.currentTimeMillis(), tz: TimeZone = KST): String {
        val newest = photos.maxByOrNull { it.time } ?: return "사진 없음"
        if (newest.time <= 0) return "${photos.size}장"
        return "${titleOf(newest.time, ViewMode.DAY, now, tz)} · ${photos.size}장"
    }

    private fun dayNumber(c: Calendar): Long {
        // 달력 날짜(연·월·일)만으로 날짜 차이를 센다 — 시간대·서머타임과 무관하다.
        return java.time.LocalDate.of(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        ).toEpochDay()
    }

    private fun weekName(c: Calendar): String = when (c.get(Calendar.DAY_OF_WEEK)) {
        Calendar.SUNDAY -> "일"
        Calendar.MONDAY -> "월"
        Calendar.TUESDAY -> "화"
        Calendar.WEDNESDAY -> "수"
        Calendar.THURSDAY -> "목"
        Calendar.FRIDAY -> "금"
        else -> "토"
    }

    fun formatTime(millis: Long, tz: TimeZone = KST): String {
        if (millis <= 0) return ""
        val f = SimpleDateFormat("a h:mm", Locale.KOREA)
        f.timeZone = tz
        return f.format(Date(millis))
    }
}
