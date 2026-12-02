package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.0 — 정렬 기준. */
class PhotoOrderTest {

    private fun photo(id: Long, name: String, time: Long, size: Long = 1000L): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = name,
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = size,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/"
    )

    private val list = listOf(
        photo(1, "b.jpg", 3_000L, 300L),
        photo(2, "A.jpg", 1_000L, 900L),
        photo(3, "c.jpg", 2_000L, 600L)
    )

    @Test
    fun newestPutsLatestFirst() {
        assertEquals(listOf(1L, 3L, 2L), PhotoOrder.NEWEST.apply(list).map { it.id })
    }

    @Test
    fun oldestPutsEarliestFirst() {
        assertEquals(listOf(2L, 3L, 1L), PhotoOrder.OLDEST.apply(list).map { it.id })
    }

    @Test
    fun nameIsCaseInsensitive() {
        assertEquals(listOf(2L, 1L, 3L), PhotoOrder.NAME.apply(list).map { it.id })
    }

    @Test
    fun sizePutsLargestFirst() {
        assertEquals(listOf(2L, 3L, 1L), PhotoOrder.SIZE.apply(list).map { it.id })
    }

    @Test
    fun labelsAreSamsungStyle() {
        assertEquals(listOf("최신순", "오래된순", "이름순", "크기순"), PhotoOrder.values().map { it.label })
        assertEquals(PhotoOrder.OLDEST, PhotoOrder.NEWEST.next())
        assertEquals(PhotoOrder.NEWEST, PhotoOrder.SIZE.next())
    }

    @Test
    fun onlyOldestAscendsGroups() {
        assertFalse(PhotoOrder.NEWEST.groupAscending())
        assertTrue(PhotoOrder.OLDEST.groupAscending())
    }

    @Test
    fun orderParsesFromStoredName() {        assertEquals(PhotoOrder.SIZE, PhotoOrder.of("SIZE"))
        assertEquals(PhotoOrder.NAME, PhotoOrder.of("name"))
        assertEquals(PhotoOrder.NEWEST, PhotoOrder.of("알 수 없음"))
        assertEquals(PhotoOrder.NEWEST, PhotoOrder.of(null))
    }

    /**
     * v2.2.5 — 촬영일이 없는 사진(카톡 사진·옛 스캔·스크린샷)도 제 날짜 자리에 놓이는지.
     * 사진 목록 쿼리는 `DATE_TAKEN DESC` 라 촬영일이 0 인 사진을 맨 뒤에 놓는다.
     * 앱은 `PhotoInfo.time`(촬영일이 없으면 수정일)으로 다시 정렬하므로 오늘로 튀어 오르지 않는다.
     */
    @Test
    fun `촬영일이 없던 사진은 수정일 자리에 놓인다`() {
        val mixed = listOf(
            photo(1, "없음-new.jpg", 0L).copy(modifiedAt = 3_000L),
            photo(2, "촬영-new.jpg", 2_000L),
            photo(3, "없음-old.jpg", 0L).copy(modifiedAt = 1_000L)
        )
        assertEquals(listOf(1L, 2L, 3L), PhotoOrder.NEWEST.apply(mixed).map { it.id })
        assertEquals(listOf(3L, 2L, 1L), PhotoOrder.OLDEST.apply(mixed).map { it.id })
        assertEquals("보이는 날짜는 수정일", 3_000L, mixed[0].time)
    }
}
