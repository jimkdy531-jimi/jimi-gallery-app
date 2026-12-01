package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/**
 * v2.2.3 — 편집 저장이 원본 촬영일을 지키는 규칙([EditDate]) 검증.
 *
 * 사용자 제보: "편집을 하고 나면 저장했을 때 수정한 날짜로 원본이 바뀌는 것 같다.
 * 기존 날짜로 가야 하는 거 아닐까."
 */
class EditDateTest {

    /** 기기 시간대(EXIF 날짜도 같은 기준)로 ms 를 만든다. */
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int): Long =
        Calendar.getInstance().apply {
            set(y, mo - 1, d, h, mi, s)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `EXIF 날짜 문자열을 읽는다`() {
        assertEquals(ms(2019, 4, 7, 15, 32, 8), EditDate.parseExif("2019:04:07 15:32:08"))
        // 앞뒤 공백은 무시한다.
        assertEquals(ms(2019, 4, 7, 15, 32, 8), EditDate.parseExif("  2019:04:07 15:32:08 "))
    }

    @Test
    fun `EXIF 날짜가 아니면 0`() {
        assertEquals(0L, EditDate.parseExif(null))
        assertEquals(0L, EditDate.parseExif(""))
        assertEquals(0L, EditDate.parseExif("0000:00:00 00:00:00"))
        assertEquals(0L, EditDate.parseExif("2019-04-07 15:32:08"))
        assertEquals(0L, EditDate.parseExif("4월 7일"))
    }

    @Test
    fun `EXIF 날짜로 다시 쓸 수 있다`() {
        val t = ms(2016, 11, 15, 9, 5, 0)
        assertEquals("2016:11:15 09:05:00", EditDate.formatExif(t))
        assertEquals(t, EditDate.parseExif(EditDate.formatExif(t)))
        assertNull(EditDate.formatExif(0L))
        assertNull(EditDate.formatExif(-1L))
    }

    @Test
    fun `촬영일은 MediaStore DATE_TAKEN 을 가장 먼저 믿는다`() {
        val taken = ms(2021, 8, 2, 10, 0, 0)
        val exif = "2015:01:01 01:01:01"
        assertEquals(
            taken,
            EditDate.shotAt(taken, exif, exif, exif, ms(2026, 12, 2, 8, 0, 0))
        )
    }

    @Test
    fun `DATE_TAKEN 이 없으면 EXIF 원본 - 디지털화 - 수정일 순서`() {
        val original = "2018:03:04 05:06:07"
        val digitized = "2019:01:01 00:00:00"
        val changed = "2020:02:02 02:02:02"
        assertEquals(ms(2018, 3, 4, 5, 6, 7), EditDate.shotAt(0, original, digitized, changed))
        assertEquals(ms(2019, 1, 1, 0, 0, 0), EditDate.shotAt(0, null, digitized, changed))
        assertEquals(ms(2020, 2, 2, 2, 2, 2), EditDate.shotAt(0, null, null, changed))
    }

    @Test
    fun `EXIF 도 없으면 화면이 넘긴 값, 그것도 없으면 0`() {
        val fallback = ms(2017, 5, 5, 5, 5, 5)
        assertEquals(fallback, EditDate.shotAt(0, null, null, null, fallback))
        // 촬영일을 모르면 0 — 저장한 시각으로 덮어쓰지 않는다.
        assertEquals(0L, EditDate.shotAt(0, null, null, null, 0))
        assertEquals(0L, EditDate.shotAt(0, "엉뚱한 값", "", null, 0))
    }

    @Test
    fun `수정일은 원본 값을 지키고 모를 때만 지금`() {
        val original = ms(2020, 6, 1, 12, 0, 0)
        val now = ms(2026, 12, 2, 8, 15, 0)
        assertEquals(original / 1000L, EditDate.modifiedSeconds(original, now))
        assertEquals(now / 1000L, EditDate.modifiedSeconds(0, now))
    }

    @Test
    fun `저장할 MediaStore 값 - 촬영일을 모르면 DATE_TAKEN 을 건드리지 않는다`() {
        val shot = ms(2019, 9, 9, 9, 9, 9)
        val original = ms(2020, 1, 2, 3, 4, 5)
        val now = ms(2026, 12, 2, 8, 15, 0)

        val withDate = EditDate.storeValues(shot, original, now)
        assertEquals(shot, withDate["taken"])
        assertEquals(original / 1000L, withDate["modified"])

        val withoutDate = EditDate.storeValues(0, original, now)
        assertNull(withoutDate["taken"])
        assertEquals(original / 1000L, withoutDate["modified"])
    }
}
