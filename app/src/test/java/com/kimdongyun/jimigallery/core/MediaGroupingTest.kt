package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** 날짜 묶음(오늘·어제·월·연도) 계산 검증. */
class MediaGroupingTest {

    private val kst: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance(kst).apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private fun photo(id: Long, time: Long, name: String = "IMG_$id.jpg"): PhotoInfo =
        PhotoInfo(
            id = id, uriString = "content://media/external/images/media/$id", name = name,
            mime = "image/jpeg", takenAt = time, modifiedAt = time, size = 1000L,
            width = 100, height = 100, bucket = "카메라", relPath = "DCIM/카메라/"
        )

    @Test
    fun dayLabelsUseTodayYesterdayAndDate() {
        val now = at(2026, 11, 29, 6)
        assertEquals("오늘", MediaGrouping.titleOf(at(2026, 11, 29, 1), ViewMode.DAY, now, kst))
        assertEquals("어제", MediaGrouping.titleOf(at(2026, 11, 28, 23), ViewMode.DAY, now, kst))
        assertEquals("11월 20일 (금)", MediaGrouping.titleOf(at(2026, 11, 20), ViewMode.DAY, now, kst))
        assertEquals("2025년 3월 5일 (수)", MediaGrouping.titleOf(at(2025, 3, 5), ViewMode.DAY, now, kst))
    }

    @Test
    fun monthAndYearLabels() {
        val now = at(2026, 11, 29, 6)
        assertEquals("이번 달", MediaGrouping.titleOf(at(2026, 11, 2), ViewMode.MONTH, now, kst))
        assertEquals("10월", MediaGrouping.titleOf(at(2026, 10, 2), ViewMode.MONTH, now, kst))
        assertEquals("2025년 10월", MediaGrouping.titleOf(at(2025, 10, 2), ViewMode.MONTH, now, kst))
        assertEquals("올해", MediaGrouping.titleOf(at(2026, 1, 2), ViewMode.YEAR, now, kst))
        assertEquals("2024년", MediaGrouping.titleOf(at(2024, 1, 2), ViewMode.YEAR, now, kst))
    }

    @Test
    fun groupsAreNewestFirstAndKeepEveryPhoto() {
        val now = at(2026, 11, 29, 6)
        val list = listOf(
            photo(1, at(2026, 11, 29, 1)),
            photo(2, at(2026, 11, 29, 2)),
            photo(3, at(2026, 11, 28, 9)),
            photo(4, at(2026, 10, 1, 9))
        )
        val days = MediaGrouping.groups(list, ViewMode.DAY, now, kst)
        assertEquals(listOf("오늘", "어제", "10월 1일 (목)"), days.map { it.title })
        assertEquals(2, days[0].photos.size)
        assertEquals(4, days.sumOf { it.photos.size })

        val months = MediaGrouping.groups(list, ViewMode.MONTH, now, kst)
        assertEquals(listOf("이번 달", "10월"), months.map { it.title })

        val years = MediaGrouping.groups(list, ViewMode.YEAR, now, kst)
        assertEquals(listOf("올해"), years.map { it.title })
    }

    @Test
    fun keySortsChronologically() {
        assertTrue(
            MediaGrouping.keyOf(at(2026, 11, 29), ViewMode.DAY, kst) >
                MediaGrouping.keyOf(at(2026, 11, 28), ViewMode.DAY, kst)
        )
        assertTrue(
            MediaGrouping.keyOf(at(2026, 11, 1), ViewMode.MONTH, kst) >
                MediaGrouping.keyOf(at(2025, 12, 1), ViewMode.MONTH, kst)
        )
    }

    @Test
    fun summaryShowsCountAndBytes() {
        val one = photo(1, at(2026, 11, 29))
        assertTrue(MediaGrouping.summary(listOf(one)).startsWith("1장 · "))
    }
}
