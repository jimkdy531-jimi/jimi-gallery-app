package com.kimdongyun.jimigallery

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes

/**
 * v2.0.0 디자인 바탕 — 순수 검정 + 정교한 다크 표면 + 하나의 파란 포인트.
 *
 * 사진이 주인공이 되도록 테두리·장식을 최소화하고, 글씨는 큰 배율(sp)에서도
 * 잘리지 않도록 maxLines/ellipsize 를 넉넉히 둔다.
 */
object Palette {
    val BG = Color.parseColor("#000000")
    val SURFACE = Color.parseColor("#121214")
    val SURFACE_2 = Color.parseColor("#1C1C1F")
    val SURFACE_3 = Color.parseColor("#26262B")
    val CHIP = Color.parseColor("#1F1F23")
    val TEXT = Color.parseColor("#FFFFFF")
    val SUB = Color.parseColor("#B0B0B8")
    val SUB_2 = Color.parseColor("#8A8A93")
    val ACCENT = Color.parseColor("#4C8DFF")
    val ACCENT_DIM = Color.parseColor("#2B4C86")
    val ACCENT_SOFT = Color.parseColor("#16243D")
    val DIVIDER = Color.parseColor("#242428")
    val HAIRLINE = Color.parseColor("#33FFFFFF")
    val DANGER = Color.parseColor("#FF6B6B")
    val DANGER_SOFT = Color.parseColor("#3A1518")
    val OK = Color.parseColor("#4ADE80")
    val WARN = Color.parseColor("#FBBF24")
    val STAR = Color.parseColor("#FFC53D")

    /** 예전 이름 호환(설정 화면 등). */
    val CARD = SURFACE
    val CARD_2 = SURFACE_2

    fun alpha(color: Int, fraction: Float): Int = Color.argb(
        (fraction.coerceIn(0f, 1f) * 255).toInt(),
        Color.red(color), Color.green(color), Color.blue(color)
    )
}

/** 화면 밀도에 맞춘 dp. */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

/** 둥근 모서리 배경. stroke 를 주면 테두리가 생긴다. */
fun roundedBackground(
    color: Int,
    radiusPx: Int,
    strokeColor: Int? = null,
    strokePx: Int = 1
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    setColor(color)
    cornerRadius = radiusPx.toFloat()
    if (strokeColor != null) setStroke(strokePx, strokeColor)
}

/** 위→아래 그라데이션(상단 오버레이·하단 페이드). */
fun verticalGradient(top: Int, bottom: Int): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))

/** 앨범 카드·뷰어 아래쪽에 까는 어두운 그라데이션. */
fun bottomFade(bottomColor: Int = Color.parseColor("#E6000000"), topColor: Int = Color.TRANSPARENT): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(bottomColor, topColor))

/** 뷰어 상단 어두운 페이드(상태바 글씨가 사진 위에서도 읽히게). */
fun topFade(): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#B3000000"), Color.TRANSPARENT))

/** 글자·아이콘을 만드는 짧은 도우미. */
object Ui {

    fun text(
        ctx: Context,
        value: String,
        sizeSp: Float = 15f,
        color: Int = Palette.TEXT,
        bold: Boolean = false,
        maxLines: Int = 0,
        ellipsizeEnd: Boolean = false
    ): TextView = TextView(ctx).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        if (maxLines > 0) {
            this.maxLines = maxLines
            if (ellipsizeEnd) ellipsize = TextUtils.TruncateAt.END
        }
    }

    fun icon(
        ctx: Context,
        @DrawableRes res: Int,
        tint: Int = Palette.TEXT,
        sizeDp: Int = 24,
        paddingDp: Int = 0
    ): ImageView = ImageView(ctx).apply {
        setImageResource(res)
        setColorFilter(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
        if (paddingDp > 0) setPadding(ctx.dp(paddingDp), ctx.dp(paddingDp), ctx.dp(paddingDp), ctx.dp(paddingDp))
    }

    /** 누를 수 있는 원형(또는 둥근) 아이콘 버튼. 큰 글씨에서도 터치 영역 48dp 이상. */
    fun iconButton(
        ctx: Context,
        @DrawableRes res: Int,
        tint: Int = Palette.TEXT,
        sizeDp: Int = 44,
        iconDp: Int = 22,
        background: Int = Palette.alpha(Color.WHITE, 0.08f),
        onClick: () -> Unit
    ): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
        this.background = roundedBackground(background, ctx.dp(sizeDp / 2))
        isClickable = true
        isFocusable = true
        addView(icon(ctx, res, tint, iconDp))
        setOnClickListener { onClick() }
    }

    fun vertical(ctx: Context, vararg children: View): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        for (c in children) addView(c)
    }

    fun horizontal(ctx: Context, vararg children: View): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        for (c in children) addView(c)
    }

    fun space(ctx: Context, heightDp: Int = 8): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(1, ctx.dp(heightDp))
    }

    fun hairline(ctx: Context): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        setBackgroundColor(Palette.alpha(Color.WHITE, 0.06f))
    }

    /** 얇은 구분선이 있는 한 줄 섹션 제목. */
    fun sectionTitle(ctx: Context, title: String, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(4), ctx.dp(16), ctx.dp(4), ctx.dp(8))
            addView(
                text(ctx, title, 16f, Palette.SUB, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            if (action != null && onAction != null) {
                addView(text(ctx, action, 14f, Palette.ACCENT).apply {
                    setPadding(ctx.dp(10), ctx.dp(4), ctx.dp(4), ctx.dp(4))
                    setOnClickListener { onAction() }
                })
            }
        }

    /** 화면 폭을 채우는 한 줄(가로 스크롤 없는 칩 줄). */
    fun row(ctx: Context, vararg children: View): LinearLayout = horizontal(ctx, *children).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    /** 부드러운 등장(살짝 떠오르며 나타나기). */
    fun riseIn(view: View, delayMs: Long = 0L) {
        view.alpha = 0f
        view.translationY = view.resources.displayMetrics.density * 10f
        view.animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(220L).start()
    }

    /** 누를 때 살짝 줄어드는 손맛(카드·타일). */
    fun pressable(view: View) {
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90L).start()
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
            }
            false
        }
    }

    /** 큰 글씨 배율에서 잘리지 않도록 줄 높이를 여유 있게. */
    fun lineSpacing(tv: TextView, extraDp: Float = 2f) {
        tv.setLineSpacing(tv.context.dpf(extraDp), 1f)
    }

    fun spToPx(ctx: Context, sp: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, ctx.resources.displayMetrics).toInt()
}

/**
 * 아래에서 올라오는 시트(정보·메뉴). Material 라이브러리 없이 Dialog 로 만든다.
 * 내용이 길면 스크롤되고, 큰 글씨에서도 화면 위로 넘치지 않는다.
 */
class SlideUpSheet(context: Context) {

    val dialog: Dialog = Dialog(context)
    private val root: LinearLayout
    private val body: LinearLayout

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.SURFACE)
            setPadding(0, context.dp(8), 0, context.dp(18))
        }
        // 위쪽 손잡이
        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(38), context.dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = context.dp(4)
                bottomMargin = context.dp(10)
            }
            background = roundedBackground(Palette.SURFACE_3, context.dp(2))
        })
        val scroll = ScrollView(context).apply { isFillViewport = true }
        body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), 0, context.dp(20), context.dp(8))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
            attributes = attributes.apply {
                windowAnimations = android.R.style.Animation_Dialog
            }
        }
        // 모서리를 둥글게(아래는 화면 끝에 붙는다).
        root.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height + context.dp(24), context.dpf(22f))
            }
        }
        root.clipToOutline = true
    }

    fun title(value: String): SlideUpSheet {
        body.addView(Ui.text(dialog.context, value, 20f, Palette.TEXT, bold = true).apply {
            setPadding(0, dialog.context.dp(4), 0, dialog.context.dp(10))
        })
        return this
    }

    fun subtitle(value: String): SlideUpSheet {
        body.addView(Ui.text(dialog.context, value, 14f, Palette.SUB).apply {
            setPadding(0, 0, 0, dialog.context.dp(10))
            Ui.lineSpacing(this, 3f)
        })
        return this
    }

    fun content(v: View): SlideUpSheet {
        body.addView(v)
        return this
    }

    /** 줄 하나(아이콘 + 제목 + 부제). 누르면 닫고 동작. */
    fun row(
        @DrawableRes iconRes: Int,
        label: String,
        detail: String? = null,
        tint: Int = Palette.TEXT,
        onClick: (() -> Unit)? = null
    ): SlideUpSheet {
        val ctx = dialog.context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(2), ctx.dp(12), ctx.dp(2), ctx.dp(12))
            minimumHeight = ctx.dp(56)
        }
        row.addView(Ui.icon(ctx, iconRes, tint, 22), LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply {
            rightMargin = ctx.dp(14)
        })
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(ctx, label, 16f, tint))
        if (!detail.isNullOrBlank()) {
            col.addView(Ui.text(ctx, detail, 13f, Palette.SUB_2, maxLines = 2, ellipsizeEnd = true).apply {
                setPadding(0, ctx.dp(2), 0, 0)
            })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (onClick != null) {
            row.isClickable = true
            row.setOnClickListener {
                dialog.dismiss()
                onClick()
            }
        }
        body.addView(row)
        body.addView(Ui.hairline(ctx))
        return this
    }

    fun show() {
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (dialog.context.resources.displayMetrics.heightPixels * 0.86f).toInt()
        )
        root.translationY = dialog.context.dpf(40f)
        root.animate().translationY(0f).setDuration(220L).start()
    }
}

/** Material 스타일의 둥근 알약 칩 하나. 선택되면 파란 채움. */
fun pillChip(ctx: Context, label: String, selected: Boolean, onClick: () -> Unit): TextView =
    TextView(ctx).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(if (selected) Color.WHITE else Palette.SUB)
        setPadding(ctx.dp(14), ctx.dp(8), ctx.dp(14), ctx.dp(8))
        background = roundedBackground(
            if (selected) Palette.ACCENT else Palette.SURFACE_2,
            ctx.dp(20)
        )
        isClickable = true
        setOnClickListener { onClick() }
    }
