package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes

/** 하단 알약 바 한 칸(아이콘 + 이름). */
data class BarAction(
    val label: String,
    @DrawableRes val icon: Int,
    val tint: Int = Color.WHITE,
    val onClick: () -> Unit
)

/**
 * 삼성 갤러리(One UI) 모양의 공통 조각 — v2.2.0.
 *
 * - 반투명 둥근 알약 바(하단 5칸·선택 모드 4~5칸)
 * - 위쪽 원형 뒤로가기, 오른쪽 알약 캡슐(여러 아이콘 묶음)
 * - 선택 표시 원(○ / ✓)
 */
object SamsungUi {

    /** 떠 있는 알약 바 — 아이콘과 이름을 세로로 쌓아 같은 폭으로 나눈다. */
    fun floatingBar(ctx: Context, actions: List<BarAction>, maxWidthDp: Int = 0): LinearLayout {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(6), ctx.dp(7), ctx.dp(6), ctx.dp(7))
            background = roundedBackground(Color.parseColor("#E6121214"), ctx.dp(28), Color.parseColor("#26FFFFFF"))
            elevation = ctx.dpf(8f)
        }
        for (a in actions) {
            val item = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = a.label
                minimumWidth = ctx.dp(56)
                setPadding(ctx.dp(8), ctx.dp(2), ctx.dp(8), ctx.dp(2))
                addView(ImageView(ctx).apply {
                    setImageResource(a.icon)
                    setColorFilter(a.tint)
                    layoutParams = LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                addView(Ui.text(ctx, a.label, 12f, a.tint, maxLines = 1).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, ctx.dp(3), 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                setOnClickListener { a.onClick() }
            }
            Ui.pressable(item)
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        if (maxWidthDp > 0) {
            bar.layoutParams = LinearLayout.LayoutParams(
                ctx.dp(maxWidthDp), ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        return bar
    }

    /** 위쪽 원형 버튼(뒤로가기 등) — 반투명 검정 원. */
    fun roundButton(
        ctx: Context,
        @DrawableRes icon: Int,
        description: String,
        sizeDp: Int = 46,
        background: Int = Color.parseColor("#66000000"),
        onClick: () -> Unit
    ): FrameLayout = FrameLayout(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
        this.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(background)
        }
        isClickable = true
        isFocusable = true
        contentDescription = description
        addView(ImageView(ctx).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(ctx.dp(24), ctx.dp(24)).apply { gravity = Gravity.CENTER }
        })
        setOnClickListener { onClick() }
    }

    /** 오른쪽 알약 캡슐 — 아이콘 여러 개를 한 덩어리로. */
    fun capsuleBar(
        ctx: Context,
        icons: List<Triple<Int, String, () -> Unit>>,
        paddingDp: Int = 6
    ): LinearLayout {
        val capsule = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(paddingDp), ctx.dp(4), ctx.dp(paddingDp), ctx.dp(4))
            background = roundedBackground(Color.parseColor("#B3121214"), ctx.dp(26), Color.parseColor("#26FFFFFF"))
        }
        for ((icon, desc, action) in icons) {
            val b = ImageView(ctx).apply {
                setImageResource(icon)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(46), ctx.dp(46)).apply {
                    setMargins(ctx.dp(2), 0, ctx.dp(2), 0)
                }
                setPadding(ctx.dp(11), ctx.dp(11), ctx.dp(11), ctx.dp(11))
                contentDescription = desc
                isClickable = true
                setOnClickListener { action() }
            }
            capsule.addView(b)
        }
        return capsule
    }

    /** 작은 알약(텍스트) — 취소·전체 등. */
    fun pillText(
        ctx: Context,
        text: String,
        selected: Boolean = false,
        tint: Int = Color.WHITE,
        onClick: () -> Unit
    ): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(if (selected) Color.WHITE else tint)
        setPadding(ctx.dp(16), ctx.dp(9), ctx.dp(16), ctx.dp(9))
        maxLines = 1
        background = roundedBackground(
            if (selected) Palette.ACCENT else Color.parseColor("#B3121214"),
            ctx.dp(22),
            if (selected) null else Color.parseColor("#26FFFFFF")
        )
        isClickable = true
        setOnClickListener { onClick() }
    }

    /**
     * 선택 원 — 삼성 갤러리의 체크 표시.
     * [checked] 가 null 이면 '전체 선택' 토글(비어 있는 원).
     */
    fun selectCircle(ctx: Context, sizeDp: Int = 26, checked: Boolean? = null): FrameLayout {
        val ring = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (checked == true) {
                    setColor(Palette.ACCENT)
                    setStroke(ctx.dp(1), Color.WHITE)
                } else {
                    setColor(Color.parseColor("#40000000"))
                    setStroke(ctx.dp(2), Color.WHITE)
                }
            }
        }
        if (checked == true) {
            ring.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(ctx.dp(sizeDp - 8), ctx.dp(sizeDp - 8)).apply {
                    gravity = Gravity.CENTER
                }
            })
        }
        return ring
    }
}
