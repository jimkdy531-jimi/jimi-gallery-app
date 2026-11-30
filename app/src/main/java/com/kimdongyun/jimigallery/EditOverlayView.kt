package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * 편집 화면의 손그림·모자이크·글자 미리보기 층 — v2.2.0.
 *
 * 손을 떼기 전까지의 움직임을 여기서 바로 그려 주고(빠른 반응),
 * 손을 떼면 [com.kimdongyun.jimigallery.core.EditSpec] 에 넣어 사진에 실제로 그린다.
 * 좌표는 모두 화면 안 사진 영역 기준 0~1 비율이다.
 */
class EditOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 지금 긋고 있는 선(x,y,x,y… 0~1). */
    var stroke: List<Float> = emptyList()
    var strokeColor: Int = Color.RED
    var strokeWidth: Float = 0.012f

    /** 지금 잡고 있는 모자이크 영역(0~1). */
    var mosaic: RectF? = null

    /** 옮기는 중인 글자. */
    var text: String = ""
    var textX: Float = 0.5f
    var textY: Float = 0.5f
    var textSize: Float = 0.09f
    var textColor: Int = Color.WHITE
    var showText: Boolean = false

    /** 사진이 실제로 그려지는 화면 안 사각형(FIT_CENTER). */
    var imageRect: RectF = RectF(0f, 0f, 1f, 1f)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun clearStroke() {
        stroke = emptyList()
        invalidate()
    }

    fun clearAll() {
        stroke = emptyList()
        mosaic = null
        showText = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = imageRect
        if (r.width() <= 1f || r.height() <= 1f) return

        if (mosaic != null && mosaic!!.width() > 0f) {
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#804C8DFF")
            val m = mosaic!!
            val left = r.left + m.left * r.width()
            val top = r.top + m.top * r.height()
            val right = r.left + m.right * r.width()
            val bottom = r.top + m.bottom * r.height()
            canvas.drawRect(left, top, right, bottom, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * resources.displayMetrics.density
            paint.color = Color.WHITE
            canvas.drawRect(left, top, right, bottom, paint)
        }

        if (stroke.size >= 4) {
            paint.style = Paint.Style.STROKE
            paint.color = strokeColor
            paint.strokeWidth = (strokeWidth * minOf(r.width(), r.height())).coerceAtLeast(2f)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            val path = Path()
            path.moveTo(r.left + stroke[0] * r.width(), r.top + stroke[1] * r.height())
            var i = 2
            while (i + 1 < stroke.size) {
                path.lineTo(r.left + stroke[i] * r.width(), r.top + stroke[i + 1] * r.height())
                i += 2
            }
            canvas.drawPath(path, paint)
        }

        if (showText && text.isNotBlank()) {
            textPaint.style = Paint.Style.FILL
            textPaint.color = textColor
            textPaint.textSize = (textSize * r.width()).coerceAtLeast(12f)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.setShadowLayer(textPaint.textSize * 0.12f, 0f, textPaint.textSize * 0.04f, 0x99000000.toInt())
            canvas.drawText(text, r.left + textX * r.width(), r.top + textY * r.height(), textPaint)
        }
    }
}
