package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.2.2 휴지통 규칙 — 폰 공용 휴지통을 쓸 수 있는 버전, 확인창 묶음, 안내 문구.
 *
 * 사용자 제보: "두 번 지우기 불편하네." — 지미 갤러리에서 지운 사진이 삼성 갤러리에는 남아
 * 같은 사진을 두 번 지워야 했다. 그래서 안드로이드 11+ 는 폰 공용 휴지통을 쓴다.
 */
class TrashPolicyTest {

    @Test
    fun sharedTrashStartsAtAndroid11() {
        assertFalse("안드로이드 10(API 29)은 공용 휴지통이 없다", TrashPolicy.usesSystemTrash(29))
        assertTrue("안드로이드 11(API 30)부터", TrashPolicy.usesSystemTrash(30))
        assertTrue(TrashPolicy.usesSystemTrash(34))
        assertTrue(TrashPolicy.usesSystemTrash(35))
    }

    @Test
    fun batchesNeverExceedOneDialog() {
        assertTrue("한 확인창은 2,000개 상한 아래", TrashPolicy.BATCH_SIZE <= TrashPolicy.MAX_REQUEST_URIS)
        assertEquals(0, TrashPolicy.batchCount(0))
        assertEquals(1, TrashPolicy.batchCount(1))
        assertEquals(1, TrashPolicy.batchCount(TrashPolicy.BATCH_SIZE))
        assertEquals(2, TrashPolicy.batchCount(TrashPolicy.BATCH_SIZE + 1))
        // 4,683장(처음 업로드한 사진 수)도 나눠서.
        assertEquals(6, TrashPolicy.batchCount(4_683))
    }

    @Test
    fun chunkKeepsOrderAndSize() {
        val items = (1..2_500).toList()
        val chunks = TrashPolicy.chunk(items)
        assertEquals(listOf(800, 800, 800, 100), chunks.map { it.size })
        assertEquals(items, chunks.flatten())
        assertTrue(TrashPolicy.chunk(emptyList<Int>()).isEmpty())
        assertEquals(listOf(listOf(1, 2), listOf(3)), TrashPolicy.chunk(listOf(1, 2, 3), 2))
    }

    @Test
    fun moveMessageTalksAboutTheSharedTrash() {
        val shared = TrashPolicy.moveMessage(system = true)
        assertTrue(shared, shared.contains("폰 공용 휴지통"))
        assertTrue(shared, shared.contains("삼성 갤러리"))
        // 예전 방식(안드로이드 10 이하)은 앱에서만 감춘다는 것을 분명히 말한다.
        val legacy = TrashPolicy.moveMessage(system = false)
        assertTrue(legacy, legacy.contains("갤러리에서만 감춥니다"))
        assertFalse(legacy, legacy.contains("공용 휴지통"))
    }

    @Test
    fun screenSubtitleDiffersByRoute() {
        assertTrue(TrashPolicy.subtitle(system = true).startsWith("폰 공용 휴지통"))
        assertTrue(TrashPolicy.subtitle(system = false).startsWith("30일 동안 보관"))
        assertTrue(TrashPolicy.moveTitle(3), TrashPolicy.moveTitle(3).startsWith("3개"))
    }

    @Test
    fun screenInfoMentionsSamsungGalleryOnlyForSharedTrash() {
        val shared = TrashPolicy.screenInfo(system = true)
        assertTrue(shared, shared.contains("삼성 갤러리"))
        assertTrue(shared, shared.contains("자동으로 지웁니다"))
        val legacy = TrashPolicy.screenInfo(system = false)
        assertTrue(legacy, legacy.contains("저절로 지워지지 않습니다"))
    }

    @Test
    fun legacyNoticeOffersMigration() {
        val notice = TrashPolicy.legacyNotice(4)
        assertTrue(notice, notice.contains("4장"))
        assertTrue(notice, notice.contains("공용 휴지통"))
        assertEquals("공용 휴지통으로 옮기기 (4장)", TrashPolicy.legacyMigrateLabel(4))
    }

    @Test
    fun daysLeftRoundsUpAndNeverNegative() {
        val day = 24L * 60L * 60L * 1000L
        val now = 1_000_000_000_000L
        assertEquals(0, TrashPolicy.daysLeft(0, now))
        assertEquals(0, TrashPolicy.daysLeft(now - 1, now))
        assertEquals(1, TrashPolicy.daysLeft(now + 1, now))
        assertEquals(1, TrashPolicy.daysLeft(now + day, now))
        assertEquals(2, TrashPolicy.daysLeft(now + day + 1, now))
        assertEquals(30, TrashPolicy.daysLeft(now + 30 * day, now))
    }

    @Test
    fun doneMessagesSayTheSameThingTheUserWillSee() {
        assertTrue(TrashPolicy.moveDone(2), TrashPolicy.moveDone(2).startsWith("2개"))
        assertTrue(TrashPolicy.moveDone(2), TrashPolicy.moveDone(2).contains("삼성 갤러리"))
        assertTrue(TrashPolicy.moveDoneLegacy(2), TrashPolicy.moveDoneLegacy(2).contains("30일"))
        assertTrue(TrashPolicy.restoreDone(3), TrashPolicy.restoreDone(3).startsWith("3개"))
    }
}
