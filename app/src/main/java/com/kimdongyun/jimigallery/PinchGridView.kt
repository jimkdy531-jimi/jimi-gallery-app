package com.kimdongyun.jimigallery

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ListView
import kotlin.math.roundToInt

/**
 * 두 손가락 핀치로 그리드 열 수를 바꾸는 ListView.
 *
 * 사진 탭·앨범 상세가 이 목록을 쓴다. 손가락 두 개가 닿으면 그때부터 스크롤을 멈추고
 * 확대·축소 배율을 열 수(3~5)로 바꾼다. 손을 떼면 바뀐 열 수가 그대로 남는다.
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
        if (ev.pointerCount >= 2) return true
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount >= 2 || pinching) {
            detector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
            }
            return true
        }
        return super.onTouchEvent(ev)
    }
}
