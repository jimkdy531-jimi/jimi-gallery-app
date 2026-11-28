package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.6 드래그 범위 선택 계산 검증.
 * 그리드 순서(시작 번호~지금 번호)가 선택/해제로 어떻게 반영되는지 확인한다.
 */
class DragSelectionTest {

    private val ids = listOf(10L, 11L, 12L, 13L, 14L, 15L)

    @Test
    fun beginsWithTheTouchedPhoto() {
        val r = DragRangeSelection(ids)
        val out = r.begin(2, emptySet())
        assertTrue(r.started)
        assertTrue("선택되지 않은 사진에서 시작하면 더한다", r.adding)
        assertEquals(setOf(12L), out)
    }

    @Test
    fun draggingDownSelectsTheWholeRange() {
        val r = DragRangeSelection(ids)
        r.begin(1, emptySet())
        val out = r.applyTo(4)
        assertEquals(linkedSetOf(11L, 12L, 13L, 14L), out)
    }

    @Test
    fun draggingUpSelectsTheRangeInBetween() {
        val r = DragRangeSelection(ids)
        r.begin(4, setOf(10L))
        val out = r.applyTo(2)
        assertEquals("거꾸로 끌어도 그 사이가 선택된다: $out", linkedSetOf(10L, 12L, 13L, 14L), out)
    }

    @Test
    fun draggingBackNarrowsTheRange() {
        val r = DragRangeSelection(ids)
        r.begin(0, emptySet())
        assertEquals(4, r.applyTo(3).size)
        assertEquals("되돌아가면 범위도 줄어든다", linkedSetOf(10L, 11L), r.applyTo(1))
    }

    @Test
    fun startingOnASelectedPhotoDeselectsTheRange() {
        val r = DragRangeSelection(ids)
        val before = linkedSetOf(11L, 12L, 15L)
        r.begin(1, before)
        assertFalse("이미 선택된 사진에서 시작하면 뺀다", r.adding)
        assertEquals("처음 댄 사진도 함께 해제된다", linkedSetOf(15L), r.applyTo(2))
        assertEquals("범위를 넓히면 그만큼 더 빠진다", linkedSetOf(15L), r.applyTo(3))
    }

    @Test
    fun photosOutsideTheRangeStayAsTheyWere() {
        val r = DragRangeSelection(ids)
        r.begin(2, linkedSetOf(10L, 15L))
        assertEquals(linkedSetOf(10L, 12L, 13L, 15L), r.applyTo(3))
    }

    @Test
    fun beforeTheDragStartsNothingChanges() {
        val r = DragRangeSelection(ids)
        // 시작 전에는 손가락 위치가 무엇이든 아무것도 더하지 않는다.
        assertEquals(emptySet<Long>(), r.applyTo(4))
        assertFalse(r.started)
    }

    @Test
    fun indexIsClampedAtBothEnds() {
        val r = DragRangeSelection(ids)
        r.begin(1, emptySet())
        assertEquals(linkedSetOf(10L, 11L), r.applyTo(-5))
        assertEquals("끝을 넘어가도 마지막 사진까지", linkedSetOf(11L, 12L, 13L, 14L, 15L), r.applyTo(99))
    }

    @Test
    fun emptyGridIsHarmless() {
        val r = DragRangeSelection(emptyList())
        assertEquals("빈 그리드에서는 기존 선택을 그대로", linkedSetOf(1L, 2L), r.begin(0, linkedSetOf(1L, 2L)))
        assertFalse(r.started)
        assertEquals("범위를 더할 수 없으니 기존 선택 그대로", linkedSetOf(1L, 2L), r.applyTo(3))
    }

    @Test
    fun endResetsForTheNextDrag() {
        val r = DragRangeSelection(ids)
        r.begin(0, emptySet())
        r.end()
        assertFalse(r.started)
        assertEquals(emptySet<Long>(), r.applyTo(3))
    }
}
