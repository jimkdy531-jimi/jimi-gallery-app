package com.kimdongyun.jimigallery.core

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 콜라주 배치 계산 — v2.2.0.
 *
 * 고른 사진 장수에 맞춰 정사각(또는 원본 비율) 한 장 안에 칸을 나눈다.
 * 값은 모두 0~1 비율이라 화면 크기와 상관없이 같은 배치가 나온다.
 */
data class CollageCell(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h
}

object CollageLayout {

    /** 사진 장수에 알맞은 (가로, 세로) 칸 수. */
    fun grid(count: Int): Pair<Int, Int> = when {
        count <= 1 -> 1 to 1
        count == 2 -> 2 to 1
        count == 3 -> 3 to 1
        count == 4 -> 2 to 2
        count == 5 -> 3 to 2
        count == 6 -> 3 to 2
        count == 7 -> 3 to 3
        count == 8 -> 3 to 3
        else -> 3 to ceil(count / 3f).toInt().coerceAtMost(4)
    }

    /**
     * 칸 목록. [gap] 은 칸 사이 여백(전체 폭 대비)이다.
     * 마지막 줄이 덜 차면 남는 칸은 만들지 않는다(사진만 채운다).
     */
    fun cells(count: Int, gap: Float = 0.008f): List<CollageCell> {
        if (count <= 0) return emptyList()
        val (cols, rows) = grid(count)
        val cellW = (1f - gap * (cols - 1)) / cols
        val cellH = (1f - gap * (rows - 1)) / rows
        val out = ArrayList<CollageCell>(count)
        for (i in 0 until count) {
            val r = i / cols
            val c = i % cols
            out.add(
                CollageCell(
                    x = c * (cellW + gap),
                    y = r * (cellH + gap),
                    w = cellW,
                    h = cellH
                )
            )
        }
        return out
    }

    /** 사진 장수에 맞춘 결과 사진 크기(정사각). */
    fun canvasSide(count: Int, maxSide: Int): Int = maxSide.coerceIn(480, 4000)

    /**
     * 한 칸 안에 사진을 꽉 채우는 자리(가운데 자르기).
     * 사진 비율(srcW:srcH)을 칸 비율(cellW:cellH)에 맞춰 넘치는 쪽을 잘라 낸다.
     */
    fun coverRect(cellW: Float, cellH: Float, srcW: Int, srcH: Int): CollageCell {
        if (srcW <= 0 || srcH <= 0 || cellW <= 0f || cellH <= 0f) {
            return CollageCell(0f, 0f, cellW, cellH)
        }
        val cellRatio = cellW / cellH
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        return if (srcRatio > cellRatio) {
            // 사진이 더 넓다 → 좌우를 잘라 낸다.
            val w = cellRatio / srcRatio
            CollageCell((1f - w) / 2f, 0f, w, 1f)
        } else {
            // 사진이 더 길다 → 위아래를 잘라 낸다.
            val h = srcRatio / cellRatio
            CollageCell(0f, (1f - h) / 2f, 1f, h)
        }
    }

    /** 배경(남는 칸)을 채울 색 — 어두운 회색. */
    const val BACKGROUND = 0xFF121214.toInt()

    /** 칸 하나의 픽셀 사각형(왼쪽, 위, 너비, 높이). */
    fun pixelRect(cell: CollageCell, side: Int): IntArray {
        val l = (cell.x * side).roundToInt()
        val t = (cell.y * side).roundToInt()
        val r = ((cell.x + cell.w) * side).roundToInt()
        val b = ((cell.y + cell.h) * side).roundToInt()
        return intArrayOf(l, t, (r - l).coerceAtLeast(1), (b - t).coerceAtLeast(1))
    }

    /** 고른 장수로 콜라주를 만들 수 있는가(최대 9장). */
    const val MAX_PHOTOS = 9

    fun supported(count: Int): Boolean = count in 1..MAX_PHOTOS

    /** 미리보기용 격자 힌트(테스트·설명에 쓴다). */
    fun describe(count: Int): String {
        val (c, r) = grid(count)
        return "${count}장 · ${c}×${r}"
    }

    /** 전체 칸이 화면을 빈틈없이 덮는지(간격 포함) — 배치 검산용. */
    fun coversAll(cells: List<CollageCell>, gap: Float, tolerance: Float = 0.001f): Boolean {
        if (cells.isEmpty()) return false
        val cols = cells.count { kotlin.math.abs(it.y - cells[0].y) < tolerance }
        val rows = ceil(cells.size.toFloat() / cols).toInt()
        val expectedW = cols * cells[0].w + (cols - 1) * gap
        val expectedH = rows * cells[0].h + (rows - 1) * gap
        return kotlin.math.abs(expectedW - 1f) < 0.02f && kotlin.math.abs(expectedH - 1f) < 0.02f
    }

    /** 칸 수가 많을수록 칸이 작아지므로 최소 크기를 넘는지 본다. */
    fun minimumCellSide(count: Int, sidePx: Int): Int {
        val (c, r) = grid(count)
        return minOf(sidePx / c, sidePx / r)
    }

    @Suppress("unused")
    private fun root(count: Int): Int = sqrt(count.toFloat()).toInt()
}
