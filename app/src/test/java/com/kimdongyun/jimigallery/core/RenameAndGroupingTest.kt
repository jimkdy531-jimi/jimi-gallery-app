package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.0 — 이름 바꾸기 규칙과 정렬이 들어간 날짜 묶음. */
class RenameAndGroupingTest {

    @Test
    fun splitKeepsExtension() {
        assertEquals("IMG_2025" to ".jpg", RenameRules.split("IMG_2025.jpg"))
        assertEquals("사진" to "", RenameRules.split("사진"))
        assertEquals("a.b" to ".png", RenameRules.split("a.b.png"))
    }

    @Test
    fun sanitizeReplacesReservedCharacters() {
        assertEquals("가족_여행_2026", RenameRules.sanitize("가족/여행:2026"))
        assertEquals("이름", RenameRules.sanitize("  이름\t "))
        assertEquals("", RenameRules.sanitize("   "))
        assertFalse(RenameRules.sanitize("a?b*c").contains("?"))
    }

    @Test
    fun withExtensionKeepsOriginalExtension() {
        assertEquals("우리 가족.jpg", RenameRules.withExtension("우리 가족", ".jpg"))
        assertEquals("사진.jpg", RenameRules.withExtension("   ", ".jpg"))
    }

    @Test
    fun batchNamesAddNumbering() {
        val names = RenameRules.batchNames("여행", listOf("a.jpg", "b.png", "c.jpg"))
        assertEquals("여행_01.jpg", names[0])
        assertEquals("여행_02.png", names[1])
        assertEquals("여행_03.jpg", names[2])
        assertEquals("이름은 겹치지 않는다", names.size, names.toSet().size)
    }

    @Test
    fun albumNameSanitizes() {
        assertEquals("부동산_토지", RenameRules.albumName("부동산/토지"))
        assertEquals("새 앨범", RenameRules.albumName("  "))
    }

    @Test
    fun sameNameIsCaseInsensitive() {
        assertTrue(RenameRules.isSameName("IMG.JPG", "img.jpg"))
        assertFalse(RenameRules.isSameName("IMG.JPG", "IMG2.JPG"))
    }

    // ---------------------------------------------------------------- 날짜 묶음 + 정렬
    private fun photo(id: Long, time: Long): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = "IMG_$id.jpg",
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 100L,
        width = 10,
        height = 10,
        bucket = "카메라",
        relPath = "DCIM/카메라/"
    )

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test
    fun newestShowsRecentGroupFirst() {
        val list = listOf(photo(1, now), photo(2, now - 3 * day), photo(3, now - 3 * day))
        val groups = MediaGrouping.groups(list, ViewMode.DAY, now)
        assertEquals("오늘", groups[0].title)
        assertEquals(1, groups[0].photos.size)
        assertEquals("3일 전 묶음이 뒤", 2, groups[1].photos.size)
    }

    @Test
    fun oldestShowsOldGroupFirstAndAscendingInside() {
        val list = listOf(photo(1, now), photo(2, now - 3 * day), photo(3, now - 3 * day + 1000))
        val groups = MediaGrouping.groups(list, ViewMode.DAY, now, order = PhotoOrder.OLDEST)
        assertTrue("오래된 묶음이 앞", groups[0].photos.first().id == 2L)
        assertEquals("두 번째 묶음이 오늘", "오늘", groups.last().title)
    }

    @Test
    fun nameOrderAppliesInsideGroup() {
        val list = listOf(
            photo(1, now).copy(name = "b.jpg"),
            photo(2, now).copy(name = "a.jpg"),
            photo(3, now).copy(name = "c.jpg")
        )
        val groups = MediaGrouping.groups(list, ViewMode.DAY, now, order = PhotoOrder.NAME)
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), groups[0].photos.map { it.name })
    }

    @Test
    fun sizeOrderPutsLargestFirst() {
        val list = listOf(
            photo(1, now).copy(size = 10L),
            photo(2, now).copy(size = 90L),
            photo(3, now).copy(size = 50L)
        )
        val groups = MediaGrouping.groups(list, ViewMode.DAY, now, order = PhotoOrder.SIZE)
        assertEquals(listOf(90L, 50L, 10L), groups[0].photos.map { it.size })
    }

    @Test
    fun albumOrderCycles() {
        assertEquals(AlbumOrder.NAME, AlbumOrder.RECENT.next())
        assertEquals(AlbumOrder.COUNT, AlbumOrder.NAME.next())
        assertEquals(AlbumOrder.RECENT, AlbumOrder.COUNT.next())
        assertEquals(AlbumOrder.COUNT, AlbumOrder.of("count"))
        assertEquals(AlbumOrder.RECENT, AlbumOrder.of("?"))

    }
}
