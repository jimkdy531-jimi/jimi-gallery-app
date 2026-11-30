package com.kimdongyun.jimigallery.core

/**
 * 편집 화면에서 사진 위에 얹는 요소들 — v2.2.0 (텍스트·그리기·모자이크).
 *
 * 자리·크기는 모두 **0~1 비율**이라 미리보기(작은 화면)와 저장(큰 원본)에서 같은 위치에 놓인다.
 */
data class TextStamp(
    val text: String,
    /** 글자 기준점(가로 0~1, 세로 0~1 — 세로는 글자 아래선). */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    /** 전체 폭 대비 글자 크기(0.02~0.4). */
    val size: Float = 0.09f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val bold: Boolean = true,
    /** 흰 글씨가 밝은 사진에서도 보이도록 그림자. */
    val shadow: Boolean = true
) {
    val isUsable: Boolean get() = text.isNotBlank()

    fun normalized(): TextStamp = copy(
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f),
        size = size.coerceIn(0.02f, 0.4f)
    )

    fun movedTo(nx: Float, ny: Float): TextStamp = copy(
        x = nx.coerceIn(0f, 1f),
        y = ny.coerceIn(0f, 1f)
    )
}

/** 손으로 그린 선 하나. [points] 는 x,y,x,y… 0~1 비율 목록. */
data class DrawStroke(
    val points: List<Float> = emptyList(),
    val color: Int = 0xFFFF3B30.toInt(),
    /** 짧은 변 대비 굵기(0.002~0.08). */
    val width: Float = 0.012f
) {
    val isUsable: Boolean get() = points.size >= 4

    fun bounds(): FloatArray {
        if (points.size < 2) return floatArrayOf(0f, 0f, 0f, 0f)
        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        var i = 0
        while (i + 1 < points.size) {
            val x = points[i]
            val y = points[i + 1]
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            i += 2
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }
}

/** 모자이크(픽셀화) 영역 — 0~1 비율. */
data class MosaicRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun normalized(): MosaicRegion = MosaicRegion(
        left.coerceIn(0f, 1f),
        top.coerceIn(0f, 1f),
        right.coerceIn(0f, 1f),
        bottom.coerceIn(0f, 1f)
    )

    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    /** 너무 작은(손떨림) 영역은 무시한다. */
    val isUsable: Boolean get() = width >= 0.01f && height >= 0.01f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    companion object {
        /** 두 점으로 영역을 만든다(어느 쪽에서 끌어도 같은 결과). */
        fun between(x1: Float, y1: Float, x2: Float, y2: Float): MosaicRegion = MosaicRegion(
            minOf(x1, x2).coerceIn(0f, 1f),
            minOf(y1, y2).coerceIn(0f, 1f),
            maxOf(x1, x2).coerceIn(0f, 1f),
            maxOf(y1, y2).coerceIn(0f, 1f)
        )
    }
}

/** 그리기·텍스트 색 — 편집 화면 색 칩. */
object StampColors {
    val WHITE = 0xFFFFFFFF.toInt()
    val BLACK = 0xFF000000.toInt()
    val RED = 0xFFFF3B30.toInt()
    val ORANGE = 0xFFFF9F0A.toInt()
    val YELLOW = 0xFFFFD60A.toInt()
    val GREEN = 0xFF34C759.toInt()
    val BLUE = 0xFF0A84FF.toInt()
    val PURPLE = 0xFFBF5AF2.toInt()

    val ALL: List<Int> = listOf(WHITE, BLACK, RED, ORANGE, YELLOW, GREEN, BLUE, PURPLE)

    fun name(color: Int): String = when (color) {
        WHITE -> "흰색"
        BLACK -> "검정"
        RED -> "빨강"
        ORANGE -> "주황"
        YELLOW -> "노랑"
        GREEN -> "초록"
        BLUE -> "파랑"
        PURPLE -> "보라"
        else -> "색"
    }
}
