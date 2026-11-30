package com.kimdongyun.jimigallery.core

import kotlin.math.abs

/**
 * 편집 필터 프리셋 — v2.2.0.
 *
 * 안드로이드 `ColorMatrix` 와 같은 4×5(20개) 배열을 쓴다(오프셋은 0~255 기준).
 * 값이 순수 데이터라 화면 없이 테스트할 수 있다.
 */
data class FilterPreset(val name: String, val matrix: FloatArray) {

    val isNeutral: Boolean get() = matrix.contentEquals(NEUTRAL_MATRIX)

    /** 밝기·대비·채도([AdjustSpec])와 겹쳐 쓸 색 행렬. */
    fun combinedWith(adjust: AdjustSpec): FloatArray = ColorMatrices.multiply(adjust.colorMatrix(), matrix)

    fun contentEquals(other: FloatArray): Boolean {
        if (matrix.size != other.size) return false
        for (i in matrix.indices) if (abs(matrix[i] - other[i]) > 0.0001f) return false
        return true
    }

    companion object {
        val NEUTRAL_MATRIX = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )

        val NONE = FilterPreset("원본", NEUTRAL_MATRIX)

        val CLEAR = FilterPreset(
            "선명",
            floatArrayOf(
                1.16f, 0f, 0f, 0f, -18f,
                0f, 1.16f, 0f, 0f, -18f,
                0f, 0f, 1.16f, 0f, -18f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val NATURAL = FilterPreset(
            "자연",
            floatArrayOf(
                1.08f, -0.02f, -0.02f, 0f, 4f,
                -0.02f, 1.08f, -0.02f, 0f, 4f,
                -0.02f, -0.02f, 1.08f, 0f, 4f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val WARM = FilterPreset(
            "따뜻함",
            floatArrayOf(
                1.12f, 0.02f, 0f, 0f, 6f,
                0.02f, 1.04f, 0f, 0f, 2f,
                0f, 0f, 0.94f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val COOL = FilterPreset(
            "차갑게",
            floatArrayOf(
                0.94f, 0f, 0f, 0f, -4f,
                0f, 1.02f, 0.02f, 0f, 2f,
                0.02f, 0.03f, 1.14f, 0f, 8f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val DRAMA = FilterPreset(
            "드라마",
            floatArrayOf(
                1.34f, -0.12f, -0.12f, 0f, -28f,
                -0.12f, 1.34f, -0.12f, 0f, -28f,
                -0.12f, -0.12f, 1.34f, 0f, -28f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val MONO = FilterPreset(
            "흑백",
            floatArrayOf(
                0.299f, 0.587f, 0.114f, 0f, 0f,
                0.299f, 0.587f, 0.114f, 0f, 0f,
                0.299f, 0.587f, 0.114f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val VINTAGE = FilterPreset(
            "빈티지",
            floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val FILM = FilterPreset(
            "필름",
            floatArrayOf(
                0.94f, 0.04f, 0.02f, 0f, 16f,
                0.02f, 0.96f, 0.04f, 0f, 14f,
                0.02f, 0.04f, 0.94f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val ALL: List<FilterPreset> = listOf(NONE, CLEAR, NATURAL, WARM, COOL, DRAMA, MONO, VINTAGE, FILM)

        fun at(index: Int): FilterPreset = ALL.getOrElse(index) { NONE }
    }
}

/** 색 행렬 곱셈 — 편집(밝기·대비·채도)과 필터를 겹칠 때 쓴다. */
object ColorMatrices {

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (col in 0 until 5) {
                var v = 0f
                for (k in 0 until 4) v += a[row * 5 + k] * b[k * 5 + col]
                if (col == 4) v += a[row * 5 + 4]
                out[row * 5 + col] = v
            }
        }
        return out
    }

    fun isIdentity(m: FloatArray): Boolean {
        val id = FilterPreset.NEUTRAL_MATRIX
        if (m.size != id.size) return false
        for (i in m.indices) if (abs(m[i] - id[i]) > 0.0001f) return false
        return true
    }
}
