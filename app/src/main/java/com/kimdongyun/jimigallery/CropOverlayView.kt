package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.kimdongyun.jimigallery.core.CropMath
import com.kimdongyun.jimigallery.core.CropRect
import kotlin.math.abs
import kotlin.math.min

/**
 * 자르기 영역을 손가락으로 잡고 옮기는 화면. v2.1.0
 *
 * - 사진 위에 자르기 사각형을 그리고 바깥은 어둡게 가린다.
 * - 네 모서리·네 변 손잡이를 끌어 크기를 바꾸고, 안쪽을 끌면 통째로 옮긴다.
 * - 비율(자유·1:1·4:3·16:9)을 고르면 그 비율을 지킨다.
 * - 좌표는 모두 0~1 비율이라 화면 크기·사진 크기와 상관없이 그대로 저장 값이 된다.
 */
class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 사진(회전·반전된, 자르기 전) 크기. */
    var imageWidth: Int = 0
        set(value) { field = value; invalidate() }
    var imageHeight: Int = 0
        set(value) { field = value; invalidate() }

    /** 고정 비율(가로/세로). null 이면 자유. */
    var aspect: Float? = null
        private set

    var crop: CropRect = CropRect.FULL
        private set

    /** 손가락을 뗄 때마다 알린다(적용 전에도 화면 갱신용으로 쓴다). */
    var onChange: ((CropRect) -> Unit)? = null

    private var mode = MODE_NONE
    private var downX = 0f
    private var downY = 0f
    private var startRect = CropRect.FULL

    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = dp(1.6f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x55FFFFFF
        strokeWidth = dp(1f)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = dp(3.2f)
        strokeCap = Paint.Cap.ROUND
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    /** 화면 안에서 사진이 실제로 그려지는 사각형(FIT_CENTER). */
    fun imageRect(): RectF? {
        if (imageWidth <= 0 || imageHeight <= 0 || width <= 0 || height <= 0) return null
        val s = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
        val w = imageWidth * s
        val h = imageHeight * s
        val l = (width - w) / 2f
        val t = (height - h) / 2f
        return RectF(l, t, l + w, t + h)
    }

    /** 자르기 사각형을 화면 좌표로. */
    fun cropRectPx(): RectF? {
        val img = imageRect() ?: return null
        return RectF(
            img.left + crop.left * img.width(),
            img.top + crop.top * img.height(),
            img.left + crop.right * img.width(),
            img.top + crop.bottom * img.height()
        )
    }

    fun setCrop(rect: CropRect) {
        crop = rect.normalized()
        invalidate()
    }

    /** 비율을 고른다. 비율을 고르면 그 비율에 맞는 가장 큰 영역을 가운데에 잡는다. */
    fun setAspect(value: Float?) {
        aspect = value
        crop = if (value == null) crop.normalized() else CropMath.centered(value, imageWidth, imageHeight)
        invalidate()
        onChange?.invoke(crop)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val img = imageRect() ?: return
        val c = cropRectPx() ?: return

        // 사진 바깥 + 자르기 바깥을 어둡게.
        canvas.drawRect(0f, 0f, width.toFloat(), c.top, dimPaint)
        canvas.drawRect(0f, c.bottom, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRect(0f, c.top, c.left, c.bottom, dimPaint)
        canvas.drawRect(c.right, c.top, width.toFloat(), c.bottom, dimPaint)

        canvas.drawRect(c, borderPaint)

        // 삼분할 안내선
        for (i in 1..2) {
            val x = c.left + c.width() * i / 3f
            val y = c.top + c.height() * i / 3f
            canvas.drawLine(x, c.top, x, c.bottom, gridPaint)
            canvas.drawLine(c.left, y, c.right, y, gridPaint)
        }

        // 모서리 ㄱ자 손잡이
        val len = min(dp(22f), min(c.width(), c.height()) / 3f)
        // 좌상
        canvas.drawLine(c.left, c.top, c.left + len, c.top, handlePaint)
        canvas.drawLine(c.left, c.top, c.left, c.top + len, handlePaint)
        // 우상
        canvas.drawLine(c.right, c.top, c.right - len, c.top, handlePaint)
        canvas.drawLine(c.right, c.top, c.right, c.top + len, handlePaint)
        // 좌하
        canvas.drawLine(c.left, c.bottom, c.left + len, c.bottom, handlePaint)
        canvas.drawLine(c.left, c.bottom, c.left, c.bottom - len, handlePaint)
        // 우하
        canvas.drawLine(c.right, c.bottom, c.right - len, c.bottom, handlePaint)
        canvas.drawLine(c.right, c.bottom, c.right, c.bottom - len, handlePaint)

        // 변 가운데 작은 표시
        val tick = dp(12f)
        canvas.drawLine(c.centerX() - tick / 2, c.top, c.centerX() + tick / 2, c.top, handlePaint)
        canvas.drawLine(c.centerX() - tick / 2, c.bottom, c.centerX() + tick / 2, c.bottom, handlePaint)
        canvas.drawLine(c.left, c.centerY() - tick / 2, c.left, c.centerY() + tick / 2, handlePaint)
        canvas.drawLine(c.right, c.centerY() - tick / 2, c.right, c.centerY() + tick / 2, handlePaint)

        // 사진 영역과 자르기 영역이 다를 때만 사진 테두리를 흐리게.
        if (img.left < c.left - 1 || img.top < c.top - 1 || img.right > c.right + 1 || img.bottom > c.bottom + 1) {
            // (안내용이라 따로 그리지 않는다)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val img = imageRect() ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startRect = crop
                mode = handleAt(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == MODE_NONE) return true
                val dx = (event.x - downX) / img.width()
                val dy = (event.y - downY) / img.height()
                crop = when (mode) {
                    MODE_MOVE -> CropMath.moved(startRect, dx, dy)
                    else -> CropMath.resized(startRect, mode - MODE_HANDLE_0, dx, dy, aspect, imageWidth, imageHeight)
                }
                invalidate()
                onChange?.invoke(crop)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mode != MODE_NONE) {
                    crop = crop.normalized()
                    invalidate()
                    onChange?.invoke(crop)
                }
                mode = MODE_NONE
                return true
            }
        }
        return true
    }

    /** 누른 지점이 손잡이면 그 번호, 안쪽이면 [MODE_MOVE], 아니면 [MODE_NONE]. */
    private fun handleAt(x: Float, y: Float): Int {
        val c = cropRectPx() ?: return MODE_NONE
        val r = dp(26f)
        val h = dp(22f)
        val near = { v: Float, target: Float -> abs(v - target) <= r }
        // 모서리 먼저
        if (near(x, c.left) && near(y, c.top)) return MODE_HANDLE_0 + 0
        if (near(x, c.right) && near(y, c.top)) return MODE_HANDLE_0 + 1
        if (near(x, c.left) && near(y, c.bottom)) return MODE_HANDLE_0 + 2
        if (near(x, c.right) && near(y, c.bottom)) return MODE_HANDLE_0 + 3
        // 변
        if (near(y, c.top) && x > c.left + h && x < c.right - h) return MODE_HANDLE_0 + 4
        if (near(y, c.bottom) && x > c.left + h && x < c.right - h) return MODE_HANDLE_0 + 5
        if (near(x, c.left) && y > c.top + h && y < c.bottom - h) return MODE_HANDLE_0 + 6
        if (near(x, c.right) && y > c.top + h && y < c.bottom - h) return MODE_HANDLE_0 + 7
        if (c.contains(x, y)) return MODE_MOVE
        return MODE_NONE
    }

    companion object {
        private const val MODE_NONE = 0
        private const val MODE_MOVE = 1
        /** 손잡이 8개(0~7)는 MODE_HANDLE_0 + 번호. */
        private const val MODE_HANDLE_0 = 2
    }
}
