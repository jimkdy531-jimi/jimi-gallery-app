package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.0 — 앨범 그룹(폴더 묶음). */
class AlbumGroupsTest {

    @Test
    fun createMakesGroupWithSelectedAlbums() {
        val list = AlbumGroups.create(emptyList(), "가족 여행", listOf("카메라", "다운로드"))
        assertEquals(1, list.size)
        assertEquals("가족 여행", list[0].name)
        assertEquals(listOf("카메라", "다운로드"), list[0].albums)
    }

    @Test
    fun createWithExistingNameMergesIntoThatGroup() {
        val first = AlbumGroups.create(emptyList(), "가족", listOf("카메라"))
        val merged = AlbumGroups.create(first, "가족", listOf("다운로드"))
        assertEquals(1, merged.size)
        assertEquals(listOf("카메라", "다운로드"), merged[0].albums)
    }

    @Test
    fun albumMovesToNewGroupWhenCreatedTwice() {
        var list = AlbumGroups.create(emptyList(), "A", listOf("카메라", "다운로드"))
        list = AlbumGroups.create(list, "B", listOf("카메라"))
        assertEquals(2, list.size)
        assertEquals(listOf("다운로드"), list.first { it.name == "A" }.albums)
        assertEquals(listOf("카메라"), list.first { it.name == "B" }.albums)
        assertEquals("B", AlbumGroups.groupOf(list, "카메라")?.name)
    }

    @Test
    fun emptyGroupDisappearsWhenLastAlbumLeaves() {
        var list = AlbumGroups.create(emptyList(), "A", listOf("카메라"))
        list = AlbumGroups.removeFrom(list, "A", listOf("카메라"))
        assertTrue(list.isEmpty())
    }

    @Test
    fun addToCreatesMissingGroup() {
        val list = AlbumGroups.addTo(emptyList(), "새 그룹", listOf("카메라"))
        assertEquals("새 그룹", list[0].name)
        assertEquals(listOf("카메라"), list[0].albums)
    }

    @Test
    fun renameKeepsNamesUnique() {
        var list = AlbumGroups.create(emptyList(), "A", listOf("카메라"))
        list = AlbumGroups.create(list, "B", listOf("다운로드"))
        list = AlbumGroups.rename(list, "B", "A")
        assertEquals(2, list.size)
        assertTrue(list.map { it.name }.containsAll(listOf("A", "A 2")))
    }

    @Test
    fun pruneDropsMissingAlbums() {
        var list = AlbumGroups.create(emptyList(), "A", listOf("카메라", "다운로드", "스크린샷"))
        list = AlbumGroups.prune(list, listOf("카메라", "스크린샷"))
        assertEquals(listOf("카메라", "스크린샷"), list[0].albums)
        list = AlbumGroups.prune(list, emptyList())
        assertTrue("남은 앨범이 없으면 그룹도 사라진다", list.isEmpty())
    }

    @Test
    fun serializeRoundTrip() {
        val list = listOf(
            AlbumGroup("가족", listOf("카메라", "다운로드")),
            AlbumGroup("부동산", listOf("퇴촌 땅"))
        )
        val restored = AlbumGroups.parse(AlbumGroups.serialize(list))
        assertEquals(list, restored)
    }

    @Test
    fun brokenJsonDoesNotCrash() {
        assertTrue(AlbumGroups.parse("{oops").isEmpty())
        assertTrue(AlbumGroups.parse(null).isEmpty())
        assertTrue(AlbumGroups.parse("""[{"name":"","albums":["a"]}]""").isEmpty())
        assertTrue(AlbumGroups.parse("""[{"name":"빈 그룹","albums":[]}]""").isEmpty())
    }

    @Test
    fun cleanNameTrimsAndCaps() {
        assertEquals("가족 여행", AlbumGroups.cleanName("  가족    여행 "))
        assertEquals("새 그룹", AlbumGroups.cleanName("   "))
        assertTrue(AlbumGroups.cleanName("가".repeat(80)).length <= AlbumGroups.MAX_NAME)
    }

    @Test
    fun summaryShowsFirstNames() {
        val g = AlbumGroup("A", listOf("2024 가족", "2025 가족", "2026 가족"))
        assertEquals("가족, 가족 외 1개", AlbumGroups.summary(g))
    }

    @Test
    fun groupOfReturnsNullForUngroupedAlbum() {
        assertNull(AlbumGroups.groupOf(emptyList(), "카메라"))
    }
}
