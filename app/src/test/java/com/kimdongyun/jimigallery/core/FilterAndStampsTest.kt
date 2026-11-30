package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.0 — 편집 필터·글자·그리기·모자이크 값. */
class FilterAndStampsTest {

    @Test
    fun ninePresetsStartingWithOriginal() {
        assertEquals(9, FilterPreset.ALL.size)
        assertEquals("원본", FilterPreset.ALL[0].name)
        assertTrue(FilterPreset.ALL[0].isNeutral)
        for (p in FilterPreset.ALL) assertEquals("${p.name} 행렬 길이", 20, p.matrix.size)
    }

    @Test
    fun neutralAdjustKeepsFilterAsIs() {
        val warm = FilterPreset.WARM
        val combined = warm.combinedWith(AdjustSpec.NEUTRAL)
        for (i in 0 until 20) assertEquals(warm.matrix[i], combined[i], 0.0001f)
    }

    @Test
    fun adjustAndFilterCompose() {
        val adjust = AdjustSpec(brightness = 20, contrast = 10, saturation = -10)
        val combined = FilterPreset.MONO.combinedWith(adjust)
        assertEquals(20, combined.size)
        // 밝기 +20 은 마지막 열(오프셋)에 양수로 나타난다.
        assertTrue("밝기 오프셋", combined[4] > 0f)
        assertTrue("흑백이면 빨강 행의 초록 계수가 남는다", combined[1] > 0.3f)
    }

    @Test
    fun monoMatrixIsGrayscale() {
        val m = FilterPreset.MONO.matrix
        assertEquals(0.299f, m[0], 0.001f)
        assertEquals(0.587f, m[1], 0.001f)
        assertEquals(0.114f, m[2], 0.001f)
        assertEquals(m[0], m[5], 0.0001f)
    }

    @Test
    fun colorMatricesIdentityCheck() {
        assertTrue(ColorMatrices.isIdentity(FilterPreset.NEUTRAL_MATRIX))
        assertFalse(ColorMatrices.isIdentity(FilterPreset.CLEAR.matrix))
    }

    @Test
    fun filterAtFallsBackToNone() {
        assertEquals("원본", FilterPreset.at(0).name)
        assertEquals("원본", FilterPreset.at(99).name)
        assertEquals("흑백", FilterPreset.at(6).name)
    }

    // ---------------------------------------------------------------- 글자·선·모자이크
    @Test
    fun textStampClampsAndMoves() {
        val t = TextStamp("안녕", x = 1.4f, y = -0.3f, size = 0.9f).normalized()
        assertEquals(1f, t.x, 0.0001f)
        assertEquals(0f, t.y, 0.0001f)
        assertEquals(0.4f, t.size, 0.0001f)
        val moved = t.movedTo(0.25f, 0.75f)
        assertEquals(0.25f, moved.x, 0.0001f)
        assertEquals(0.75f, moved.y, 0.0001f)
        assertFalse(TextStamp("   ").isUsable)
    }

    @Test
    fun strokeBoundsAndUsability() {
        val s = DrawStroke(listOf(0.2f, 0.3f, 0.6f, 0.7f, 0.4f, 0.5f))
        val b = s.bounds()
        assertEquals(0.2f, b[0], 0.0001f)
        assertEquals(0.3f, b[1], 0.0001f)
        assertEquals(0.6f, b[2], 0.0001f)
        assertEquals(0.7f, b[3], 0.0001f)
        assertTrue(s.isUsable)
        assertFalse("점 하나는 선이 아니다", DrawStroke(listOf(0.5f, 0.5f)).isUsable)
    }

    @Test
    fun mosaicRegionFromTwoCorners() {
        val r = MosaicRegion.between(0.8f, 0.9f, 0.2f, 0.1f)
        assertEquals(0.2f, r.left, 0.0001f)
        assertEquals(0.1f, r.top, 0.0001f)
        assertEquals(0.8f, r.right, 0.0001f)
        assertEquals(0.9f, r.bottom, 0.0001f)
        assertTrue(r.isUsable)
        assertTrue(r.contains(0.5f, 0.5f))
        assertFalse(r.contains(0.05f, 0.5f))
        assertFalse("손떨림은 무시", MosaicRegion.between(0.5f, 0.5f, 0.505f, 0.505f).isUsable)
    }

    // ---------------------------------------------------------------- EditSpec
    @Test
    fun newEditsAreNotIdentity() {
        val base = EditSpec()
        assertTrue(base.isIdentity)
        assertFalse(base.withFilter(1).isIdentity)
        assertFalse(base.withTextAdded(TextStamp("가")).isIdentity)
        assertFalse(base.withStrokeAdded(DrawStroke(listOf(0.1f, 0.1f, 0.4f, 0.4f))).isIdentity)
        assertFalse(base.withMosaicAdded(MosaicRegion.between(0.1f, 0.1f, 0.4f, 0.4f)).isIdentity)
    }

    @Test
    fun lastStampRemovalFollowsOrder() {
        var spec = EditSpec()
            .withMosaicAdded(MosaicRegion.between(0.1f, 0.1f, 0.3f, 0.3f))
            .withTextAdded(TextStamp("가"))
            .withStrokeAdded(DrawStroke(listOf(0.1f, 0.1f, 0.4f, 0.4f)))
        spec = spec.withLastStampRemoved()
        assertEquals(0, spec.strokes.size)
        spec = spec.withLastStampRemoved()
        assertEquals(0, spec.texts.size)
        spec = spec.withLastStampRemoved()
        assertEquals(0, spec.mosaic.size)
    }

    @Test
    fun summaryMentionsEveryEdit() {
        val spec = EditSpec(rotation = 90)
            .withFilter(6)
            .withTextAdded(TextStamp("가족"))
            .withMosaicAdded(MosaicRegion.between(0.1f, 0.1f, 0.3f, 0.3f))
        val s = spec.summary()
        assertTrue(s, s.contains("90° 회전"))
        assertTrue(s, s.contains("필터 흑백"))
        assertTrue(s, s.contains("글자 1"))
        assertTrue(s, s.contains("모자이크 1"))
    }

    @Test
    fun tinyStampsAreIgnored() {
        val spec = EditSpec()
            .withTextAdded(TextStamp("   "))
            .withStrokeAdded(DrawStroke(listOf(0.5f, 0.5f)))
            .withMosaicAdded(MosaicRegion.between(0.5f, 0.5f, 0.5005f, 0.5005f))
        assertTrue("쓸 수 없는 값은 넣지 않는다", spec.isIdentity)
    }
}
