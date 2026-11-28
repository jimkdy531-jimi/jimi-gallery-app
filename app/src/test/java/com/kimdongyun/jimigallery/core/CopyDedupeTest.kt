package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SD 카드 정리안 적용의 중복 판단.
 * - 중간에 멈췄다 다시 적용해도 같은 사진을 두 벌로 만들지 않는지
 * - 이전 실행이 남긴 `(2)` 사본·잘린 파일을 안전하게 정리하는지
 */
class CopyDedupeTest {

    @Test
    fun sameNameSameSizeIsSkipped() {
        val d = CopyDedupe.decide("IMG_0001.jpg", 2_600_000L, mapOf("IMG_0001.jpg" to 2_600_000L))
        assertTrue(d.skip)
        assertEquals("IMG_0001.jpg", d.finalName)
        assertFalse(d.willCopy)
    }

    @Test
    fun sameNameDifferentSizeGetsNewName() {
        val d = CopyDedupe.decide("IMG_0001.jpg", 2_600_000L, mapOf("IMG_0001.jpg" to 1_300_000L))
        assertFalse(d.skip)
        assertEquals("IMG_0001 (2).jpg", d.finalName)
    }

    @Test
    fun newNameSkipsTakenSuffixes() {
        val existing = mapOf("IMG_0001.jpg" to 1L, "IMG_0001 (2).jpg" to 2L)
        val d = CopyDedupe.decide("IMG_0001.jpg", 99L, existing)
        assertEquals("IMG_0001 (3).jpg", d.finalName)
    }

    @Test
    fun unknownSizesNeverPretendToBeCopied() {
        // 원본 크기를 모르면 '이미 복사됐다'고 단정하지 않는다(사진을 잃는 쪽이 더 나쁘다).
        val d = CopyDedupe.decide("IMG_0001.jpg", 0L, mapOf("IMG_0001.jpg" to 2_600_000L))
        assertFalse(d.skip)
    }

    @Test
    fun partialCopyDetection() {
        assertTrue(CopyDedupe.isPartialCopy(1_200_000L, 2_600_000L))
        assertFalse(CopyDedupe.isPartialCopy(2_600_000L, 2_600_000L))
        assertFalse(CopyDedupe.isPartialCopy(2_600_001L, 2_600_000L))
        assertFalse(CopyDedupe.isPartialCopy(0L, 2_600_000L))
        assertFalse(CopyDedupe.isPartialCopy(100L, 0L))
    }

    @Test
    fun splitCopySuffixWorks() {
        assertEquals("IMG_0001.jpg" to 2, CopyDedupe.splitCopySuffix("IMG_0001 (2).jpg"))
        assertEquals("가족 사진.png" to 12, CopyDedupe.splitCopySuffix("가족 사진 (12).png"))
        assertNull(CopyDedupe.splitCopySuffix("IMG_0001.jpg"))
        assertNull(CopyDedupe.splitCopySuffix("(2).jpg"))
    }

    @Test
    fun duplicateVictimsKeepsBaseNameWhenSameSize() {
        val sizes = mapOf(
            "IMG_0001.jpg" to 2_600_000L,
            "IMG_0001 (2).jpg" to 2_600_000L,
            "IMG_0002.jpg" to 1_000_000L
        )
        val victims = CopyDedupe.duplicateVictims(sizes.keys) { sizes[it] ?: 0L }
        assertEquals(listOf("IMG_0001 (2).jpg"), victims)
    }

    @Test
    fun duplicateVictimsLeavesDifferentSizesAlone() {
        // 크기가 다르면 다른 사진일 수 있다 — 지우지 않는다.
        val sizes = mapOf("IMG_0001.jpg" to 2_600_000L, "IMG_0001 (2).jpg" to 900_000L)
        assertTrue(CopyDedupe.duplicateVictims(sizes.keys) { sizes[it] ?: 0L }.isEmpty())
    }

    @Test
    fun duplicateVictimsKeepsLowestSuffixWhenNoBaseName() {
        val sizes = mapOf(
            "IMG_0001 (3).jpg" to 100L,
            "IMG_0001 (2).jpg" to 100L
        )
        val victims = CopyDedupe.duplicateVictims(sizes.keys) { sizes[it] ?: 0L }
        assertEquals(listOf("IMG_0001 (3).jpg"), victims)
    }
}
