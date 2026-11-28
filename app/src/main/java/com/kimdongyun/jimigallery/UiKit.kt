package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * v1.0.5 삼성 갤러리(One UI) 스타일 다크 팔레트.
 * 순수 검정 바탕 + 딥 다크 카드 + 높은 대비의 흰색 글씨 + 파란 포인트.
 */
object Palette {
    val BG = Color.parseColor("#000000")
    val CARD = Color.parseColor("#141416")
    val CARD_2 = Color.parseColor("#1C1C1F")
    val CHIP = Color.parseColor("#1F1F23")
    val TEXT = Color.parseColor("#FFFFFF")
    val SUB = Color.parseColor("#A9A9B0")
    val SUB_2 = Color.parseColor("#8E8E93")
    val ACCENT = Color.parseColor("#4C8DFF")
    val ACCENT_SOFT = Color.parseColor("#16243D")
    val DIVIDER = Color.parseColor("#26262B")
    val DANGER = Color.parseColor("#FF6B6B")
    val OK = Color.parseColor("#4ADE80")
    val WARN = Color.parseColor("#FBBF24")
}

/** 화면 밀도에 맞춘 dp 값. */
fun Context.dpPx(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** 둥근 모서리 배경. stroke 를 주면 테두리가 생긴다. */
fun roundedBackground(color: Int, radiusPx: Int, strokeColor: Int? = null, strokePx: Int = 1): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = radiusPx.toFloat()
        if (strokeColor != null) setStroke(strokePx, strokeColor)
    }

/** 앨범 카드 아래쪽에 까는 어두운 그라데이션(사진 위 글씨가 잘 보이게). */
fun bottomFade(bottomColor: Int = Color.parseColor("#E6000000"), topColor: Int = Color.TRANSPARENT): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(bottomColor, topColor))
