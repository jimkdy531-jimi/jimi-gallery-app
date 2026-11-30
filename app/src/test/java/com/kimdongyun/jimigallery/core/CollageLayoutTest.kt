package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.0 — 콜라주 배치. */
class CollageLayoutTest {

    @Test
    fun gridFollowsPhotoCount() {
        assertEquals(1 to 1, CollageLayout.grid(1))
        assertEquals(2 to 1, CollageLayout.grid(2))
        assertEquals(3 to 1, CollageLayout.grid(3))
        assertEquals(2 to 2, CollageLayout.grid(4))
        assertEquals(3 to 2, CollageLayout.grid(5))
        assertEquals(3 to 2, CollageLayout.grid(6))
        assertEquals(3 to 3, CollageLayout.grid(7))
        assertEquals(3 to 3, CollageLayout.grid(9))
    }

    @Test
    fun onePhotoFillsWholeCanvas() {
        val cells = CollageLayout.cells(1)
        assertEquals(1, cells.size)
        assertEquals(0f, cells[0].x, 0.0001f)
        assertEquals(0f, cells[0].y, 0.0001f)
        assertEquals(1f, cells[0].w, 0.0001f)
        assertEquals(1f, cells[0].h, 0.0001f)
    }

    @Test
    fun fourPhotosMakeTwoByTwoWithoutOverlap() {
        val cells = CollageLayout.cells(4, gap = 0.01f)
        assertEquals(4, cells.size)
        // 왼쪽 위 칸은 (0,0), 오른쪽 아래 칸은 오른쪽·아래 끝에 붙는다.
        assertEquals(0f, cells[0].x, 0.0001f)
        assertEquals(1f, cells[3].right, 0.0001f)
        assertEquals(1f, cells[3].bottom, 0.0001f)
        // 이웃한 칸 사이에는 정확히 gap 만큼 벌어진다.
        assertEquals(0.01f, cells[1].x - cells[0].right, 0.0001f)
        assertEquals(0.01f, cells[2].y - cells[0].bottom, 0.0001f)
    }

    @Test
    fun cellsFillTheCanvas() {
        for (n in 1..9) {
            val cells = CollageLayout.cells(n, gap = 0.008f)
            assertEquals(n, cells.size)
            assertTrue("${n}장 배치가 화면을 채워야 합니다", CollageLayout.coversAll(cells, 0.008f))
        }
    }

    @Test
    fun coverRectCropsTheLongerSide() {
        // 칸이 1:1, 사진이 2:1(넓다) → 좌우를 잘라 낸다.
        val wide = CollageLayout.coverRect(1f, 1f, 200, 100)
        assertEquals(0.25f, wide.x, 0.0001f)
        assertEquals(0.5f, wide.w, 0.0001f)
        assertEquals(1f, wide.h, 0.0001f)

        // 세로로 긴 사진 → 위아래를 잘라 낸다.
        val tall = CollageLayout.coverRect(1f, 1f, 100, 200)
        assertEquals(0.5f, tall.h, 0.0001f)
        assertEquals(0.25f, tall.y, 0.0001f)
    }

    @Test
    fun pixelRectStaysInsideCanvas() {
        val cells = CollageLayout.cells(6)
        for (c in cells) {
            val r = CollageLayout.pixelRect(c, 1000)
            assertTrue("왼쪽", r[0] >= 0)
            assertTrue("위", r[1] >= 0)
            assertTrue("오른쪽 끝", r[0] + r[2] <= 1000)
            assertTrue("아래 끝", r[1] + r[3] <= 1000)
            assertTrue("너비 1 이상", r[2] >= 1)
            assertTrue("높이 1 이상", r[3] >= 1)
        }
    }

    @Test
    fun supportsUpToNine() {
        assertTrue(CollageLayout.supported(1))
        assertTrue(CollageLayout.supported(9))
        assertFalse(CollageLayout.supported(0))
        assertFalse(CollageLayout.supported(10))
        assertEquals(9, CollageLayout.MAX_PHOTOS)
    }

    @Test
    fun describeIsHumanReadable() {
        assertEquals("4장 · 2×2", CollageLayout.describe(4))
    }

    @Test
    fun emptyCountGivesNoCells() {
        assertTrue(CollageLayout.cells(0).isEmpty())
    }
}
