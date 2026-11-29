package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** v2.1.0 사진 편집 계산 검증 — 화면·저장이 같이 쓰는 값. */
class EditSpecTest {

    @Test
    fun identityChangesNothing() {
        val s = EditSpec()
        assertTrue(s.isIdentity)
        assertEquals(1200 to 800, s.orientedSize(1200, 800))
        assertEquals(1200 to 800, s.outputSize(1200, 800))
        assertEquals("바꾼 것 없음", s.summary())
    }

    @Test
    fun rotateSwapsSidesAndCarriesTheCrop() {
        val s = EditSpec(crop = CropRect(0.1f, 0.2f, 0.5f, 0.6f)).withRotationAdded(90)
        assertEquals(90, s.rotation)
        assertEquals(800 to 1200, s.orientedSize(1200, 800))
        // 시계 방향 90도: 왼쪽 = 1-아래, 위 = 왼쪽, 오른쪽 = 1-위, 아래 = 오른쪽
        assertEquals(0.4f, s.crop.left, 0.0001f)
        assertEquals(0.1f, s.crop.top, 0.0001f)
        assertEquals(0.8f, s.crop.right, 0.0001f)
        assertEquals(0.5f, s.crop.bottom, 0.0001f)
    }

    @Test
    fun fourRotationsReturnHome() {
        var s = EditSpec(crop = CropRect(0.1f, 0.2f, 0.5f, 0.6f))
        repeat(4) { s = s.withRotationAdded(90) }
        assertEquals(0, s.rotation % 360)
        assertEquals(0.1f, s.crop.left, 0.0001f)
        assertEquals(0.2f, s.crop.top, 0.0001f)
        assertEquals(0.5f, s.crop.right, 0.0001f)
        assertEquals(0.6f, s.crop.bottom, 0.0001f)
    }

    @Test
    fun rotateLeftIsTheSameAsThreeRights() {
        val a = EditSpec().withRotationAdded(-90)
        assertEquals(270, a.rotation)
        assertEquals(270, EditSpec().withRotationAdded(90).withRotationAdded(90).withRotationAdded(90).rotation)
    }

    @Test
    fun flipMirrorsTheCrop() {
        val s = EditSpec(crop = CropRect(0.1f, 0.2f, 0.5f, 0.6f)).withFlip()
        assertTrue(s.flipH)
        assertEquals(0.5f, s.crop.left, 0.0001f)
        assertEquals(0.9f, s.crop.right, 0.0001f)
        assertFalse(s.withFlip().flipH)
    }

    @Test
    fun outputSizeFollowsTheCrop() {
        val s = EditSpec(crop = CropRect(0.25f, 0.5f, 0.75f, 1f))
        assertEquals(600 to 400, s.outputSize(1200, 800))
    }

    @Test
    fun centeredSquareOnAWidePhoto() {
        val r = CropMath.centered(1f, 1600, 1000)
        assertEquals(0.625f, r.width, 0.001f)
        assertEquals(1f, r.height, 0.001f)
        assertEquals((1f - 0.625f) / 2f, r.left, 0.001f)
    }

    @Test
    fun centeredWideRatioOnATallPhoto() {
        val r = CropMath.centered(16f / 9f, 1000, 2000)
        assertEquals(1f, r.width, 0.001f)
        // 높이 = 폭 * (1000/2000) / (16/9)
        assertEquals(9f / 32f, r.height, 0.001f)
    }

    @Test
    fun movingKeepsSizeAndStaysInside() {
        val moved = CropMath.moved(CropRect(0.1f, 0.1f, 0.5f, 0.5f), 0.9f, -0.9f)
        assertEquals(0.4f, moved.width, 0.0001f)
        assertEquals(0.6f, moved.left, 0.0001f)
        assertEquals(0f, moved.top, 0.0001f)
        assertEquals(1f, moved.right, 0.0001f)
    }

    @Test
    fun freeingTheAspectJustNormalizes() {
        val r = CropMath.withAspect(CropRect(0.2f, 0.2f, 0.6f, 0.9f), null, 1000, 1000)
        assertEquals(0.2f, r.left, 0.0001f)
        assertEquals(0.9f, r.bottom, 0.0001f)
    }

    @Test
    fun aspectLockedResizeKeepsTheRatio() {
        // 1000×1000 사진에서 1:1 로 잡고 오른쪽 아래를 끈다.
        val start = CropRect(0.2f, 0.2f, 0.6f, 0.6f)
        val r = CropMath.resized(start, 3, 0.2f, 0f, 1f, 1000, 1000)
        assertEquals(r.width, r.height, 0.01f)
        assertEquals(0.2f, r.left, 0.01f)
        assertEquals(0.2f, r.top, 0.01f)
        assertTrue("넓어져야 합니다", r.width > 0.35f)
    }

    @Test
    fun resizeStopsAtMinimumSize() {
        val r = CropMath.resized(CropRect(0.2f, 0.2f, 0.5f, 0.5f), 0, 0.5f, 0.5f, null, 1000, 1000)
        assertTrue("최소 크기 유지: ${r.width}", r.width >= CropMath.MIN_SIZE - 0.0001f)
        assertTrue(r.height >= CropMath.MIN_SIZE - 0.0001f)
    }

    @Test
    fun neutralAdjustIsIdentityMatrix() {
        val m = AdjustSpec.NEUTRAL.colorMatrix()
        assertEquals(1f, m[0], 0.0001f)
        assertEquals(1f, m[6], 0.0001f)
        assertEquals(1f, m[12], 0.0001f)
        assertEquals(1f, m[18], 0.0001f)
        assertEquals(0f, m[4], 0.0001f)
    }

    @Test
    fun brightnessRaisesAndLowersTheOffset() {
        val up = AdjustSpec(brightness = 50).colorMatrix()
        val down = AdjustSpec(brightness = -50).colorMatrix()
        assertTrue(up[4] > 0f)
        assertTrue(down[4] < 0f)
        assertEquals(up[4], up[9], 0.0001f)
        assertEquals(up[9], up[14], 0.0001f)
    }

    @Test
    fun saturationZeroMakesGray() {
        val m = AdjustSpec(saturation = -100).colorMatrix()
        // 세 줄(R·G·B)의 계수가 같아지면 회색.
        assertEquals(m[0], m[5], 0.0001f)
        assertEquals(m[1], m[6], 0.0001f)
        assertEquals(m[2], m[7], 0.0001f)
    }

    @Test
    fun contrastPullsAroundMidGray() {
        val m = AdjustSpec(contrast = 100).colorMatrix()
        assertTrue("대비를 올리면 계수 > 1", m[0] > 1f)
        assertTrue("중간 회색은 그대로 — 계수*128 + 보정 = 128", kotlin.math.abs(m[0] * 128f + m[4] - 128f) < 0.5f)
    }

    @Test
    fun adjustIsClamped() {
        val a = AdjustSpec(500, -500, 500).clamped()
        assertEquals(100, a.brightness)
        assertEquals(-100, a.contrast)
        assertEquals(100, a.saturation)
    }

    @Test
    fun copyNameKeepsBaseAndAddsStamp() {
        val kst = TimeZone.getTimeZone("Asia/Seoul")
        val at = Calendar.getInstance(kst).apply {
            clear()
            set(2026, 10, 29, 10, 35, 12)
        }.time
        assertEquals("IMG_2025_편집_20261129_103512.jpg", EditNames.copyName("IMG_2025.jpg", at))
        assertEquals("사진_편집_20261129_103512.jpg", EditNames.copyName("사진", at))
        assertEquals("a_b_편집_20261129_103512.jpg", EditNames.copyName("a/b.jpg", at))
    }

    @Test
    fun copyFolderFallsBackToJimiGallery() {
        assertEquals("Pictures/JimiGallery/", EditNames.copyFolder(""))
        assertEquals("DCIM/가족/", EditNames.copyFolder("DCIM/가족"))
        assertEquals("DCIM/가족/", EditNames.copyFolder("DCIM/가족/"))
        // SD 카드의 '지미정리/…' 처럼 MediaStore 공용 폴더가 아닌 곳은 Pictures/JimiGallery 로.
        assertEquals("Pictures/JimiGallery/", EditNames.copyFolder("지미정리/가족·생활 2016-2017/"))
        assertEquals("Pictures/편집/", EditNames.copyFolder("Pictures/편집"))
        assertTrue(EditNames.isPublicFolder("DCIM/카메라"))
        assertFalse(EditNames.isPublicFolder("지미정리/카메라"))
    }
}
