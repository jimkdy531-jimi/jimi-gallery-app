package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 앱 안 휴지통(30일 보관) 규칙 검증. */
class TrashLogTest {

    private val day = 24L * 60L * 60L * 1000L

    private fun entry(id: Long, deletedAt: Long = 1_000L): TrashEntry =
        TrashEntry(id = id, deletedAt = deletedAt, name = "IMG_$id.jpg", bucket = "카메라", size = 2_000L)

    @Test
    fun addPutsNewestFirstAndReplacesSameId() {
        val first = TrashLog.add(emptyList(), listOf(entry(1, deletedAt = 10L)))
        val second = TrashLog.add(first, listOf(entry(2, deletedAt = 20L)))
        assertEquals(listOf(2L, 1L), second.map { it.id })

        val again = TrashLog.add(second, listOf(entry(1, deletedAt = 30L)))
        assertEquals(listOf(1L, 2L), again.map { it.id })
        assertEquals(30L, again.first().deletedAt)
    }

    @Test
    fun removeOnlyDropsGivenIds() {
        val list = listOf(entry(1), entry(2), entry(3))
        assertEquals(listOf(2L), TrashLog.remove(list, listOf(1L, 3L)).map { it.id })
        assertTrue(TrashLog.remove(list, emptyList()).size == 3)
    }

    @Test
    fun retentionIsThirtyDays() {
        val now = 100 * day
        val fresh = entry(1, now - 5 * day)
        val old = entry(2, now - 31 * day)
        assertFalse(TrashLog.isExpired(fresh, now))
        assertTrue(TrashLog.isExpired(old, now))
        assertEquals(listOf(2L), TrashLog.expired(listOf(fresh, old), now).map { it.id })
        assertEquals(25, TrashLog.daysLeft(fresh, now))
        assertEquals(0, TrashLog.daysLeft(old, now))
    }

    @Test
    fun statusLineExplainsRestoreAndExpiry() {
        val now = 100 * day
        assertTrue(TrashLog.statusLine(entry(1, now - day), now).startsWith("29 일 뒤 만료"))
        assertTrue(TrashLog.statusLine(entry(2, now - 40 * day), now).startsWith("만료됨"))
    }

    @Test
    fun jsonRoundTripKeepsFields() {
        val list = listOf(
            TrashEntry(1, 100L, "사진 1.jpg", "카메라", 1234L, isVideo = false),
            TrashEntry(2, 200L, "동영상.mp4", "동영상", 9999L, isVideo = true)
        )
        val json = TrashLog.serialize(list)
        val back = TrashLog.parse(json)
        assertEquals(list, back)
        assertEquals(11233L, TrashLog.totalBytes(back))
    }

    @Test
    fun brokenJsonIsIgnoredNotFatal() {
        assertTrue(TrashLog.parse(null).isEmpty())
        assertTrue(TrashLog.parse("not json").isEmpty())
        assertTrue(TrashLog.parse("[{\"name\":\"no id\"}]").isEmpty())
    }

    @Test
    fun fromPhotoCopiesIdentity() {
        val p = PhotoInfo(
            id = 7, uriString = "content://media/external/videos/media/7", name = "V.mp4",
            mime = "video/mp4", takenAt = 1, modifiedAt = 1, size = 50, width = 1, height = 1,
            bucket = "동영상", relPath = "DCIM/", kind = MediaKind.VIDEO, durationMs = 5000
        )
        val e = TrashLog.from(p, now = 42L)
        assertEquals(7L, e.id)
        assertEquals(42L, e.deletedAt)
        assertTrue(e.isVideo)
        assertEquals(50L, e.size)
    }
}
