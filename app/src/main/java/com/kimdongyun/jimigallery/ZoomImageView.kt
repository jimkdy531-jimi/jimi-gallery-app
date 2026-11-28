package com.kimdongyun.jimigallery

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 사진 크게 보기용 이미지 뷰.
 *
 * - 두 손가락 핀치로 확대·축소(1~4배), 확대 상태에서 한 손가락으로 이동.
 * - 두 번 탭하면 그 지점을 2.5배로 확대/원래대로.
 * - 1배 상태에서 좌우로 밀면 [onSwipe] 로 이전·다음, 아래로 밀면 닫기.
 * - 확대 상태에서도 경계를 넘겨 밀면 페이지가 넘어간다(삼성 갤러리와 같은 손맛).
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ImageView(context, attrs) {

    /** (dx, dy, vx, vy) → true 면 이 동작을 가져간다. */
    var onSwipe: ((Float, Float, Float, Float) -> Boolean)? = null
    var onTap: (() -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null
    /** 닫기 제스처 중 손가락 이동(배경 투명도에 쓴다). */
    var onDismissDrag: ((Float) -> Unit)? = null
    var onDismissEnd: (Float) -> Unit = {}

    private val matrixBase = Matrix()
    private var baseW = 0f
    private var baseH = 0f
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private var animator: ValueAnimator? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 1.4f

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var pointerCountAtDown = 0
    private var dragging = false
    private var dismissing = false
    private var velocity: VelocityTracker? = null

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            animator?.cancel()
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val old = scale
            val next = (old * detector.scaleFactor).coerceIn(1f, 4f)
            if (next == old) return true
            val k = next / old
            // 손가락 아래 지점이 그대로 있도록 이동량을 보정한다.
            tx = detector.focusX - k * (detector.focusX - tx)
            ty = detector.focusY - k * (detector.focusY - ty)
            scale = next
            clamp()
            applyMatrix()
            onZoomChanged?.invoke(scale)
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            if (scale < 1.02f) {
                animateTo(1f, width / 2f, height / 2f)
            }
        }
    })

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.2f) {
                animateTo(1f, e.x, e.y)
            } else {
                animateTo(2.5f, e.x, e.y)
            }
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTap?.invoke()
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true
    }

    fun setBitmap(bmp: Bitmap?) {
        animator?.cancel()
        scale = 1f
        tx = 0f
        ty = 0f
        setImageBitmap(bmp)
        prepareBase()
    }

    fun resetZoom() = animateTo(1f, width / 2f, height / 2f, instant = true)

    fun currentScale(): Float = scale

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        prepareBase()
    }

    /** 원본 비율을 유지하며 화면에 꼭 맞추는 기본 행렬을 만든다. */
    private fun prepareBase() {
        val d = drawable ?: return
        val bw = d.intrinsicWidth.toFloat()
        val bh = d.intrinsicHeight.toFloat()
        if (bw <= 0f || bh <= 0f || width <= 0 || height <= 0) return
        val s = min(width / bw, height / bh)
        baseW = bw * s
        baseH = bh * s
        matrixBase.reset()
        matrixBase.postScale(s, s)
        matrixBase.postTranslate((width - baseW) / 2f, (height - baseH) / 2f)
        clamp()
        applyMatrix()
    }

    /** 확대된 사진이 화면 밖으로 과하게 나가지 않게 한다. */
    private fun clamp() {
        val cw = baseW * scale
        val ch = baseH * scale
        val maxX = max(0f, (cw - width) / 2f)
        val maxY = max(0f, (ch - height) / 2f)
        // 확대 상태에서는 가장자리에서 살짝 넘어가도 페이지 넘김을 허용하기 위해 여유를 둔다.
        val slackX = if (scale > 1.05f) width * 0.22f else 0f
        tx = tx.coerceIn(-maxX - slackX, maxX + slackX)
        ty = ty.coerceIn(-maxY, maxY)
    }

    private fun applyMatrix() {
        val m = Matrix(matrixBase)
        m.postScale(scale, scale, width / 2f, height / 2f)
        m.postTranslate(tx, ty)
        imageMatrix = m
    }

    fun animateTo(target: Float, fx: Float, fy: Float, instant: Boolean = false) {
        val from = scale
        val to = target.coerceIn(1f, 4f)
        val fromTx = tx
        val fromTy = ty
        val targetTx: Float
        val targetTy: Float
        if (to <= 1f) {
            targetTx = 0f
            targetTy = 0f
        } else {
            val k = to / from
            targetTx = fx - k * (fx - fromTx)
            targetTy = fy - k * (fy - fromTy)
        }
        if (instant) {
            scale = to
            tx = targetTx
            ty = targetTy
            clamp()
            applyMatrix()
            onZoomChanged?.invoke(scale)
            return
        }
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                scale = from + (to - from) * t
                tx = fromTx + (targetTx - fromTx) * t
                ty = fromTy + (targetTy - fromTy) * t
                clamp()
                applyMatrix()
                onZoomChanged?.invoke(scale)
            }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gesture.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animator?.cancel()
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                pointerCountAtDown = 1
                dragging = false
                dismissing = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(event) }
                parent?.requestDisallowInterceptTouchEvent(false)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                pointerCountAtDown = event.pointerCount
                dragging = false
                dismissing = false
            }

            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (event.pointerCount >= 2 || scaleDetector.isInProgress) return true
                if (pointerCountAtDown >= 2) return true
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                val movedX = event.x - downX
                val movedY = event.y - downY
                if (!dragging && (abs(movedX) > slop || abs(movedY) > slop)) dragging = true
                if (scale > 1.05f) {
                    // 확대 상태: 이동. 경계를 넘겨 밀면 넘김 준비.
                    tx += dx
                    ty += dy
                    clamp()
                    applyMatrix()
                    if (abs(movedX) > width * 0.30f && abs(movedX) > abs(movedY) * 1.4f) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                } else if (dragging && movedY > slop && abs(movedY) > abs(movedX) * 1.2f) {
                    // 아래로 밀어 닫기 — 사진이 손가락을 따라 내려간다.
                    dismissing = true
                    ty = movedY * 0.6f
                    applyMatrix()
                    onDismissDrag?.invoke(movedY / height)
                }
            }

            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(event)
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                val vy = velocity?.yVelocity ?: 0f
                val movedX = event.x - downX
                val movedY = event.y - downY
                if (dismissing) {
                    dismissing = false
                    val shouldClose = movedY > height * 0.16f || vy > 900f
                    onDismissEnd(if (shouldClose) 1f else 0f)
                    return true
                }
                if (!dragging) return true
                dragging = false
                if (abs(movedY) > abs(movedX) && movedY > height * 0.12f && vy > 300f) {
                    onDismissEnd(1f)
                    return true
                }
                if (scale <= 1.05f) {
                    val horizontal = abs(movedX) > abs(movedY) * 1.2f
                    if (horizontal && (abs(movedX) > width * 0.16f || abs(vx) > minFling)) {
                        val handled = onSwipe?.invoke(movedX, movedY, vx, vy) == true
                        if (handled) return true
                    } else if (!horizontal && abs(movedY) > height * 0.10f) {
                        // 위로 밀면 정보를 연다(아래로 미는 닫기는 위에서 처리됨).
                        val handled = onSwipe?.invoke(movedX, movedY, vx, vy) == true
                        if (handled) return true
                    }
                } else {
                    // 확대 상태에서 가장자리를 넘겨 밀면 다음/이전으로.
                    val cw = baseW * scale
                    val edge = (cw - width) / 2f
                    if (abs(tx) > edge + width * 0.10f && abs(vx) > 300f) {
                        val handled = onSwipe?.invoke(movedX, 0f, vx, vy) == true
                        if (handled) return true
                    }
                }
                animateTo(scale, width / 2f, height / 2f, instant = false)
            }

            MotionEvent.ACTION_CANCEL -> {
                if (dismissing) {
                    dismissing = false
                    onDismissEnd(0f)
                }
                ty = 0f
                clamp()
                applyMatrix()
            }
        }
        return true
    }
}
