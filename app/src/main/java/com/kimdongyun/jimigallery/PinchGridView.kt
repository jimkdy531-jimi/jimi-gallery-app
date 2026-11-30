package com.kimdongyun.jimigallery

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.widget.ListView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 두 손가락 핀치로 그리드 열 수를 바꾸는 ListView.
 *
 * 사진 탭·앨범 상세가 이 목록을 쓴다. 손가락 두 개가 닿으면 그때부터 스크롤을 멈추고
 * 확대·축소 배율을 열 수(3~5)로 바꾼다. 손을 떼면 바뀐 열 수가 그대로 남는다.
 *
 * v2.2.1 — 두 손가락이 닿기만 해도(가만히 있어도) 목록이 손가락을 가로채 스크롤이 뚝 끊기던 것을
 * 고쳤다. 이제는 두 손가락 사이 거리가 실제로 벌어지거나 좁혀질 때만 핀치로 받는다.
 */
class PinchGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ListView(context, attrs) {

    /** 지금 열 수(바깥에서 정한다). */
    var columns: Int = 3

    /** 열 수가 바뀌려 할 때 호출된다(핀치 중에도 몇 번만). */
    var onColumnsChange: ((Int) -> Unit)? = null

    /** 핀치로 열 수를 바꾸는 중인가(스크롤 잠금). */
    var pinching = false
        private set

    private var startSpan = 0f
    private var lastProposed = 3
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    /** 두 손가락이 처음 닿았을 때의 거리(핀치로 볼지 판단하는 기준). */
    private var twoFingerSpan = 0f

    private val detector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            startSpan = if (d.currentSpan > 1f) d.currentSpan else 1f
            lastProposed = columns
            pinching = true
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            if (startSpan <= 1f || d.currentSpan <= 1f) return true
            // 손가락을 벌리면(배율↑) 칸이 작아져 열이 늘고, 오므리면 열이 줄어든다.
            val factor = d.currentSpan / startSpan
            val proposed = (columns / factor).roundToInt().coerceIn(3, 5)
            if (proposed != lastProposed) {
                lastProposed = proposed
                onColumnsChange?.invoke(proposed)
            }
            return true
        }

        override fun onScaleEnd(d: ScaleGestureDetector) {
            pinching = false
            startSpan = 0f
        }
    })

    init {
        divider = null
        dividerHeight = 0
        setBackgroundColor(Palette.BG)
        isVerticalScrollBarEnabled = false
        clipToPadding = false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (pinching) return true
        if (ev.pointerCount >= 2) {
            val span = spanOf(ev)
            if (ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN || twoFingerSpan <= 1f) {
                twoFingerSpan = span
                return super.onInterceptTouchEvent(ev)
            }
            // 두 손가락 거리가 실제로 벌어지거나 좁혀지면 그때부터 핀치로 받는다.
            if (abs(span - twoFingerSpan) > slop) {
                pinching = true
                return true
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (pinching) {
            detector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
                twoFingerSpan = 0f
            }
            return true
        }
        return super.onTouchEvent(ev)
    }

    /** 지금 닿아 있는 손가락 사이의 가장 먼 거리. */
    private fun spanOf(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        var max = 0f
        for (i in 0 until ev.pointerCount) {
            for (j in i + 1 until ev.pointerCount) {
                val d = hypot(ev.getX(i) - ev.getX(j), ev.getY(i) - ev.getY(j))
                if (d > max) max = d
            }
        }
        return max
    }
}
