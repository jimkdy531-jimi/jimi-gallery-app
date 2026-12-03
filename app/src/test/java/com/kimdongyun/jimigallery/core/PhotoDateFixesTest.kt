package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.2.6 — 사용자 제보 2("사진 편집 후 원본 덮어쓰기로 저장했을 때 최신 파일로 바뀜").
 *
 * 기기(MediaStore)가 편집한 사진의 날짜를 다시 계산해 '오늘'로 올려 버려도, 앱이 저장할 때
 * 적어 둔 원래 날짜([DateFix])로 목록을 그린다. 여기서는 그 기억 표의 규칙을 검증한다.
 */
class PhotoDateFixesTest {

    private val old = 1_468_000_000_000L // 2016-07-08 무렵
    private val now = 1_798_000_000_000L // 2026-12-03 무렵

    private fun photo(id: Long, taken: Long, added: Long = 0L, override: Long = 0L) = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = "IMG_$id.jpg",
        mime = "image/jpeg",
        takenAt = taken,
        modifiedAt = taken,
        size = 1_000L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/",
        dateAddedSec = added,
        timeOverride = override
    )

    @Test
    fun `저장했다가 다시 읽으면 같은 기억이 나온다`() {
        val map = LinkedHashMap<Long, DateFix>()
        PhotoDateFixes.upsert(map, 7L, old, addedSec = 1_700_000_000L, nowMs = now)
        val again = PhotoDateFixes.parse(PhotoDateFixes.serialize(map))
        assertEquals(map, again)
        assertEquals(old, again[7L]!!.anchorMs)
        assertEquals(1_700_000_000L, again[7L]!!.addedSec)
    }

    @Test
    fun `깨진 설정은 건너뛰고 나머지는 읽는다`() {
        val map = PhotoDateFixes.parse("7:$old:100:200;깨진값;;9:0:0:0;11:")
        assertEquals(1, map.size)
        assertEquals(old, map[7L]!!.anchorMs)
    }

    @Test
    fun `이미 기억한 날짜가 있으면 사진의 날짜가 그 값이 된다`() {
        val map = LinkedHashMap<Long, DateFix>()
        PhotoDateFixes.upsert(map, 7L, old, nowMs = now)
        // 기기가 '오늘'로 다시 계산해 놓은 줄(촬영일 없음, 수정일=지금)
        val broken = photo(7L, taken = 0L)
        val fixed = PhotoDateFixes.apply(listOf(broken), map).first()
        assertEquals(old, fixed.time)
        assertTrue(fixed.hasFixedDate)
        // 기억이 없는 사진은 그대로
        val other = PhotoDateFixes.apply(listOf(photo(8L, taken = now)), map).first()
        assertEquals(now, other.time)
        assertFalse(other.hasFixedDate)
    }

    @Test
    fun `편집한 사진이 원래 자리로 돌아간다`() {
        val map = LinkedHashMap<Long, DateFix>()
        PhotoDateFixes.upsert(map, 7L, old, nowMs = now)
        val photos = PhotoDateFixes.apply(
            listOf(
                photo(9L, taken = now),
                photo(7L, taken = now), // 편집해 '오늘'로 올라가 버린 사진
                photo(8L, taken = now - 1_000L)
            ),
            map
        )
        assertEquals(listOf(9L, 8L, 7L), PhotoOrder.NEWEST.apply(photos).map { it.id })
    }

    @Test
    fun `id 가 다른 사진에 다시 쓰였으면 기억을 쓰지 않는다`() {
        val map = LinkedHashMap<Long, DateFix>()
        PhotoDateFixes.upsert(map, 7L, old, addedSec = 1_000L, nowMs = now)
        assertEquals(old, PhotoDateFixes.anchorFor(map, 7L, addedSec = 1_000L))
        assertEquals(0L, PhotoDateFixes.anchorFor(map, 7L, addedSec = 5_000L))
        // 한쪽 값을 모르면(0) 기억을 믿는다 — 기기가 DATE_ADDED 를 안 주는 경우가 있다.
        assertEquals(old, PhotoDateFixes.anchorFor(map, 7L, addedSec = 0L))
    }

    @Test
    fun `목록에서 사라진 사진의 기억은 30일이 지나야 지운다`() {
        val map = LinkedHashMap<Long, DateFix>()
        PhotoDateFixes.upsert(map, 7L, old, nowMs = now - 1_000L) // 방금 적음
        PhotoDateFixes.upsert(map, 8L, old, nowMs = now - PhotoDateFixes.KEEP_MISSING_MS - 1L)
        val alive = setOf(9L)
        PhotoDateFixes.prune(map, alive, now)
        assertTrue("최근 기억은 남긴다", map.containsKey(7L))
        assertFalse("오래된 기억은 지운다", map.containsKey(8L))
        assertTrue("목록에 있으면 오래돼도 남긴다", run {
            val m2 = LinkedHashMap<Long, DateFix>()
            PhotoDateFixes.upsert(m2, 9L, old, nowMs = now - PhotoDateFixes.KEEP_MISSING_MS - 1L)
            PhotoDateFixes.prune(m2, setOf(9L), now)
            m2.containsKey(9L)
        })
    }

    @Test
    fun `기억은 500장까지만 남기고 오래된 것부터 지운다`() {
        val map = LinkedHashMap<Long, DateFix>()
        for (i in 1..(PhotoDateFixes.MAX_ENTRIES + 10)) {
            PhotoDateFixes.upsert(map, i.toLong(), old, nowMs = now + i)
        }
        assertEquals(PhotoDateFixes.MAX_ENTRIES, map.size)
        assertFalse("가장 오래된 기억은 지운다", map.containsKey(1L))
        assertTrue("최근 기억은 남긴다", map.containsKey((PhotoDateFixes.MAX_ENTRIES + 10).toLong()))
    }

    @Test
    fun `0 이하 값은 기억하지 않는다`() {
        val map = LinkedHashMap<Long, DateFix>()
        assertFalse(PhotoDateFixes.upsert(map, 0L, old, nowMs = now))
        assertFalse(PhotoDateFixes.upsert(map, 5L, 0L, nowMs = now))
        assertTrue(map.isEmpty())
    }
}
