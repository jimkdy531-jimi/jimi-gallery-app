package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** 검색어 해석(이름·폴더·연도·월·날짜·유형) 검증. */
class SearchQueryTest {

    private val kst: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    private fun at(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance(kst).apply {
            clear()
            set(year, month - 1, day, 10, 0, 0)
        }.timeInMillis

    private fun photo(
        id: Long,
        name: String = "IMG_$id.jpg",
        bucket: String = "카메라",
        time: Long = at(2026, 11, 28),
        video: Boolean = false
    ): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/".let { if (video) "${it}videos/media/$id" else "${it}images/media/$id" },
        name = name,
        mime = if (video) "video/mp4" else "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 1000L,
        width = 100,
        height = 100,
        bucket = bucket,
        relPath = "DCIM/$bucket/",
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE
    )

    @Test
    fun emptyQueryMatchesEverything() {
        val q = SearchQuery("")
        assertTrue(q.isEmpty)
        assertTrue(q.matches(photo(1), favorite = false))
        assertFalse(q.hasSmartFilter)
    }

    @Test
    fun yearMonthAndDateFilters() {
        val q2026 = SearchQuery("2026")
        assertTrue(q2026.matches(photo(1, time = at(2026, 3, 1)), false))
        assertFalse(q2026.matches(photo(2, time = at(2025, 3, 1)), false))

        val november = SearchQuery("11월")
        assertTrue(november.matches(photo(3, time = at(2026, 11, 5)), false))
        assertFalse(november.matches(photo(4, time = at(2026, 10, 5)), false))

        val day = SearchQuery("2026-11-28")
        assertTrue(day.matches(photo(5, time = at(2026, 11, 28)), false))
        assertFalse(day.matches(photo(6, time = at(2026, 11, 27)), false))

        val monthYear = SearchQuery("2026.11")
        assertTrue(monthYear.matches(photo(7, time = at(2026, 11, 30)), false))
        assertFalse(monthYear.matches(photo(8, time = at(2026, 12, 1)), false))
    }

    @Test
    fun typeFilters() {
        val video = photo(1, name = "VID_0001.mp4", video = true)
        val image = photo(2)
        assertTrue(SearchQuery("동영상").matches(video, false))
        assertFalse(SearchQuery("동영상").matches(image, false))
        assertTrue(SearchQuery("video").matches(video, false))
        assertTrue(SearchQuery("사진").matches(image, false))
        assertFalse(SearchQuery("사진").matches(video, false))
        assertTrue(SearchQuery("즐겨찾기").matches(image, favorite = true))
        assertFalse(SearchQuery("즐겨찾기").matches(image, favorite = false))
        assertTrue(SearchQuery("스크린샷").matches(photo(3, name = "Screenshot_1.png"), false))
    }

    @Test
    fun textSearchLooksAtNameFolderAndPath() {
        assertTrue(SearchQuery("버스").matches(photo(1, bucket = "버스"), false))
        assertTrue(SearchQuery("IMG_7").matches(photo(7), false))
        assertTrue(SearchQuery("천사").matches(photo(8, name = "천사.jpg"), false))
        assertFalse(SearchQuery("없는이름").matches(photo(9), false))
    }

    @Test
    fun mixedTermsMustAllMatch() {
        val q = SearchQuery("버스 2026")
        assertTrue(q.matches(photo(1, bucket = "버스", time = at(2026, 5, 1)), false))
        assertFalse("연도가 다르면 안 됩니다", q.matches(photo(2, bucket = "버스", time = at(2025, 5, 1)), false))
        assertFalse("폴더가 다르면 안 됩니다", q.matches(photo(3, bucket = "세방", time = at(2026, 5, 1)), false))
        assertEquals("버스 2026".split(" ").size, q.terms.size + q.years.size)
    }

    @Test
    fun summaryTextIsReadable() {
        val q = SearchQuery("2026 11월 동영상")
        assertEquals("2026년 · 11월 · 동영상", q.summaryText())
    }
}
