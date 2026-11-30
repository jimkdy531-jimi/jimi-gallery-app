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
    fun orderParsesFromStoredName() {
        assertEquals(PhotoOrder.SIZE, PhotoOrder.of("SIZE"))
        assertEquals(PhotoOrder.NAME, PhotoOrder.of("name"))
        assertEquals(PhotoOrder.NEWEST, PhotoOrder.of("알 수 없음"))
        assertEquals(PhotoOrder.NEWEST, PhotoOrder.of(null))
    }
}
