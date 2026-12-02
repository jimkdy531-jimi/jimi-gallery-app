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
 *
 * v2.1.0 — 확대가 풀리던 문제 수정:
 *  - 확대(scale > 1.01) 상태에서는 **부모에게 터치를 넘기지 않고**(requestDisallowInterceptTouchEvent),
 *    페이지 넘김·아래로 닫기 제스처를 아예 시작하지 않는다. 한 손가락은 사진 안에서만 이동한다.
 *  - 핀치가 끝나 손가락 하나가 남아도 그 손가락으로 계속 이동할 수 있고(예전에는 두 손가락
 *    제스처가 끝난 뒤의 이동을 무시했다), 남은 손가락 위치로 기준점을 다시 잡아 사진이 튀지 않는다.
 *  - 확대·이동의 초점 계산을 화면 가운데 기준으로 바로잡아 확대할 때 사진이 밀리지 않는다.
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
    private var dragging = false
    private var dismissing = false
    /** 두 손가락(핀치) 중인가 — 손가락 하나가 떨어지면 바로 false 로 둔다. */
    private var pinching = false
    private var velocity: VelocityTracker? = null

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            animator?.cancel()
            pinching = true
            // 확대 제스처가 시작되면 부모(페이지 넘김)가 끼어들지 못하게 한다.
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val old = scale
            val next = (old * detector.scaleFactor).coerceIn(1f, 4f)
            if (next == old) return true
            val k = next / old
            // 손가락 아래 지점이 그대로 있도록 이동량을 보정한다(회전 중심은 화면 가운데).
            tx = (detector.focusX - width / 2f) * (1f - k) + k * tx
            ty = (detector.focusY - height / 2f) * (1f - k) + k * ty
            scale = next
            clamp()
            applyMatrix()
            onZoomChanged?.invoke(scale)
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            pinching = false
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

    /** v2.2.0 — 화면 채우기(center-crop). false 면 화면 맞춤(fit). */
    var fillMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            scale = 1f
            tx = 0f
            ty = 0f
            prepareBase()
            applyMatrix()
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

    /** 이동량(테스트·디버그용). */
    fun currentTranslateX(): Float = tx
    fun currentTranslateY(): Float = ty

    /** 지금 확대 상태인가. 1.01배를 넘으면 확대된 것으로 본다. */
    fun isZoomed(): Boolean = scale > ZOOMED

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
        val s = if (fillMode) max(width / bw, height / bh) else min(width / bw, height / bh)
        baseW = bw * s
        baseH = bh * s
        matrixBase.reset()
        matrixBase.postScale(s, s)
        matrixBase.postTranslate((width - baseW) / 2f, (height - baseH) / 2f)
        clamp()
        applyMatrix()
    }

    /**
     * 사진이 화면 밖으로 나가지 않게 한다.
     * 확대 상태에서는 여유(slack)를 두지 않아 손가락 하나로 밀어도 사진 안에서만 움직인다.
     */
    private fun clamp() {
        val cw = baseW * scale
        val ch = baseH * scale
        val maxX = max(0f, (cw - width) / 2f)
        val maxY = max(0f, (ch - height) / 2f)
        tx = tx.coerceIn(-maxX, maxX)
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
            targetTx = (fx - width / 2f) * (1f - k) + k * fromTx
            targetTy = (fy - height / 2f) * (1f - k) + k * fromTy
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
                dragging = false
                dismissing = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(event) }
                // 확대 상태라면 이 터치가 끝날 때까지 부모가 가로채지 못하게 한다.
                parent?.requestDisallowInterceptTouchEvent(isZoomed())
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                pinching = true
                dragging = false
                dismissing = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (event.pointerCount >= 2 || pinching) {
                    // 두 손가락: 핀치에 맡기고, 다음 한 손가락 이동을 위해 기준점을 계속 맞춰 둔다.
                    lastX = event.x
                    lastY = event.y
                    return true
                }
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                val movedX = event.x - downX
                val movedY = event.y - downY
                if (!dragging && (abs(movedX) > slop || abs(movedY) > slop)) dragging = true

                if (isZoomed()) {
                    // 확대 상태: 사진 안에서만 이동한다. 페이지 넘김·닫기는 시작하지 않는다.
                    parent?.requestDisallowInterceptTouchEvent(true)
                    tx += dx
                    ty += dy
                    clamp()
                    applyMatrix()
                } else if (dragging && movedY > slop && abs(movedY) > abs(movedX) * 1.2f) {
                    // 1배 상태에서 아래로 밀어 닫기 — 사진이 손가락을 따라 내려간다.
                    dismissing = true
                    ty = movedY * 0.6f
                    applyMatrix()
                    onDismissDrag?.invoke(movedY / height)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // 두 손가락 중 하나가 떨어졌다 — 남은 손가락으로 계속 이동할 수 있게 기준점을 다시 잡는다.
                pinching = false
                val lifted = event.actionIndex
                val remain = if (lifted == 0) 1 else 0
                if (remain < event.pointerCount) {
                    lastX = event.getX(remain)
                    lastY = event.getY(remain)
                    downX = lastX
                    downY = lastY
                }
                dragging = false
                dismissIfNeededReset()
            }

            MotionEvent.ACTION_UP -> {
                pinching = false
                velocity?.addMovement(event)
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                val vy = velocity?.yVelocity ?: 0f
                val movedX = event.x - downX
                val movedY = event.y - downY
                if (dismissing) {
                    dismissing = false
                    val shouldClose = movedY > height * 0.16f || vy > 900f
                    if (!shouldClose) {
                        // v2.2.5 — 닫지 않고 손을 뗐으면 사진을 제자리로 되돌린다(밀린 채 남지 않게).
                        ty = 0f
                        clamp()
                        applyMatrix()
                    }
                    onDismissEnd(if (shouldClose) 1f else 0f)
                    return true
                }
                if (!dragging) return true
                dragging = false

                if (isZoomed()) {
                    // 확대 상태에서는 닫지도, 페이지를 넘기지도 않는다. 경계 안으로만 정리한다.
                    clamp()
                    applyMatrix()
                    return true
                }

                if (abs(movedY) > abs(movedX) && movedY > height * 0.12f && vy > 300f) {
                    onDismissEnd(1f)
                    return true
                }
                val horizontal = abs(movedX) > abs(movedY) * 1.2f
                if (horizontal && (abs(movedX) > width * 0.16f || abs(vx) > minFling)) {
                    val handled = onSwipe?.invoke(movedX, movedY, vx, vy) == true
                    if (handled) return true
                } else if (!horizontal && abs(movedY) > height * 0.10f) {
                    // 위로 밀면 정보를 연다(아래로 미는 닫기는 위에서 처리됨).
                    val handled = onSwipe?.invoke(movedX, movedY, vx, vy) == true
                    if (handled) return true
                }
                animateTo(scale, width / 2f, height / 2f, instant = false)
            }

            MotionEvent.ACTION_CANCEL -> {
                pinching = false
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

    /** 닫기 제스처 중이었다면 원래대로 돌린다(두 손가락이 들어온 경우). */
    private fun dismissIfNeededReset() {
        if (dismissing) {
            dismissing = false
            ty = 0f
            clamp()
            applyMatrix()
            onDismissEnd(0f)
        }
    }

    companion object {
        /** 이 배율을 넘으면 확대 상태로 본다. */
        const val ZOOMED = 1.01f
    }
}
