package com.kimdongyun.jimigallery

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ListView
import com.kimdongyun.jimigallery.core.DragRangeSelection
import kotlin.math.abs

/**
 * v1.0.6 사진 그리드의 **드래그 다중 선택**(삼성 갤러리 방식).
 *
 * 1. 사진을 길게 누르면 그 사진이 선택되면서 드래그 선택이 시작된다.
 * 2. 손가락을 떼지 않고 끌면 지나간 구간(시작~지금)이 연달아 선택된다.
 *    - 이미 선택된 사진에서 시작하면 그 구간이 연달아 **해제**된다.
 * 3. 화면 맨 위/아래 가장자리에 닿으면 자동으로 스크롤된다.
 * 4. 손가락을 떼면 드래그만 끝나고 선택은 그대로 남는다(이어서 톡톡 눌러 추가 가능).
 *
 * 길게 누르기 전에 손가락이 조금이라도 움직이면(일반 스크롤) 드래그 선택을 시작하지 않는다.
 * 그래서 스크롤과 충돌하지 않는다.
 */
class GridDragSelector(
    private val listView: ListView,
    private val adapter: () -> GalleryListAdapter?,
    private val density: Float,
    private val onSelectionChanged: () -> Unit,
    longPressTimeout: Long = ViewConfiguration.getLongPressTimeout().toLong(),
    private val scrollBy: (Int) -> Unit = { dy -> listView.scrollListBy(dy) }
) {

    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(listView.context).scaledTouchSlop
    private val longPressTimeout = longPressTimeout

    private var armed = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var downCell: View? = null

    private var range: DragRangeSelection? = null
    private var lastX = 0f
    private var lastY = 0f
    private var lastIndex = -1
    private var autoScrolling = false

    /** 지금 드래그 선택 중인가(손가락이 화면에 닿아 있는 동안). */
    var dragging = false
        private set

    private val longPressTick = Runnable { startDrag() }
    private val autoScrollTick = object : Runnable {
        override fun run() {
            if (!dragging) {
                autoScrolling = false
                return
            }
            val h = listView.height
            val edge = edgePx().coerceAtLeast(1)
            if (h <= 0) {
                autoScrolling = false
                return
            }
            val dy = when {
                lastY < edge -> -stepPx((edge - lastY) / edge)
                lastY > h - edge -> stepPx((lastY - (h - edge)) / edge)
                else -> 0
            }
            if (dy == 0) {
                autoScrolling = false
                return
            }
            scrollBy(dy)
            extendTo(lastX, lastY)
            handler.postDelayed(this, 16L)
        }
    }

    /**
     * 사진 칸의 터치를 받아 드래그 선택을 처리한다.
     * @return true 면 이 이벤트를 소비한다(드래그 중). false 면 평소처럼 클릭·스크롤에 맡긴다.
     */
    fun onCellTouch(cell: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downCell = cell
                downRawX = e.rawX
                downRawY = e.rawY
                armed = true
                handler.removeCallbacks(longPressTick)
                handler.postDelayed(longPressTick, longPressTimeout)
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    moveDrag(e)
                    return true
                }
                if (armed && (abs(e.rawX - downRawX) > slop || abs(e.rawY - downRawY) > slop)) {
                    // 길게 누르기 전에 움직였다 → 일반 스크롤. 드래그 선택을 포기한다.
                    cancelArm()
                }
                return false
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                cancelArm()
                if (wasDragging) {
                    endDrag()
                    return true
                }
                return false
            }
        }
        return false
    }

    /** 지금 화면에 보이는 목록이 바뀌어 드래그 상태를 버려야 할 때(선택은 건드리지 않는다). */
    fun cancel() {
        cancelArm()
        detachTouch()
    }

    // ------------------------------------------------------------ 드래그 시작/진행/끝

    private fun startDrag() {
        if (!armed || dragging) return
        val ad = adapter() ?: return
        val cell = downCell ?: return
        val p = screenToList(downRawX, downRawY)
        val idx = flatIndexAt(p[0], p[1]) ?: return
        armed = false
        handler.removeCallbacks(longPressTick)
        dragging = true
        lastX = p[0]
        lastY = p[1]
        lastIndex = idx
        cell.isPressed = false
        cell.cancelLongPress()
        // 이제부터는 목록이 이 손가락을 가로채 스크롤하지 않게 한다.
        cell.parent?.requestDisallowInterceptTouchEvent(true)
        val r = DragRangeSelection(ad.flatPhotos.map { it.id })
        range = r
        apply(r.begin(idx, ad.selected))
    }

    private fun moveDrag(e: MotionEvent) {
        val p = screenToList(e.rawX, e.rawY)
        lastX = p[0]
        lastY = p[1]
        extendTo(lastX, lastY)
        updateAutoScroll()
    }

    private fun extendTo(x: Float, y: Float) {
        val r = range ?: return
        val idx = flatIndexAt(x, y) ?: return
        if (idx == lastIndex) return
        lastIndex = idx
        apply(r.applyTo(idx))
    }

    private fun endDrag() {
        detachTouch()
        // 손을 뗀 뒤에 한 번만 목록을 정리하고 선택 바를 띄운다.
        // (끄는 도중에 배치가 바뀌면 손가락 밑 칸이 사라져 제스처가 끊긴다)
        adapter()?.notifyDataSetChanged()
        onSelectionChanged()
    }

    /** 손가락 추적 상태만 끝낸다(선택 결과는 그대로 둔다). */
    private fun detachTouch() {
        if (!dragging) return
        range?.end()
        range = null
        dragging = false
        lastIndex = -1
        stopAutoScroll()
        downCell?.parent?.requestDisallowInterceptTouchEvent(false)
        downCell = null
    }

    private fun cancelArm() {
        armed = false
        handler.removeCallbacks(longPressTick)
    }

    private fun apply(ids: Collection<Long>) {
        val ad = adapter() ?: return
        ad.selected.clear()
        ad.selected.addAll(ids)
        // 끄는 도중에는 목록을 다시 만들지 않고 보이는 칸의 ✓ 만 켜고 끈다.
        // (선택 바·글씨를 바꾸면 목록이 다시 배치되어 제스처가 끊긴다)
        ad.refreshVisibleSelection(listView)
    }

    // ------------------------------------------------------------ 자동 스크롤

    private fun updateAutoScroll() {
        val h = listView.height
        if (h <= 0) return
        val edge = edgePx()
        val inZone = lastY < edge || lastY > h - edge
        if (inZone && !autoScrolling) {
            autoScrolling = true
            handler.post(autoScrollTick)
        } else if (!inZone) {
            stopAutoScroll()
        }
    }

    private fun stopAutoScroll() {
        autoScrolling = false
        handler.removeCallbacks(autoScrollTick)
    }

    private fun edgePx(): Int = (52 * density).toInt()

    /** 가장자리에 가까울수록 조금 더 빠르게(프레임당 6~20dp). */
    private fun stepPx(ratio: Float): Int =
        ((6f + 14f * ratio.coerceIn(0f, 1f)) * density).toInt().coerceAtLeast(1)

    // ------------------------------------------------------------ 좌표 → 사진 번호

    /**
     * 손가락의 화면 좌표를 ListView 안 좌표로 옮긴다.
     * 칸 뷰가 도중에 목록에서 재활용되어도 좌표가 틀어지지 않는다.
     */
    internal fun screenToList(rawX: Float, rawY: Float): FloatArray {
        val loc = IntArray(2)
        listView.getLocationOnScreen(loc)
        return floatArrayOf(rawX - loc[0], rawY - loc[1])
    }

    /** ListView 좌표 (x, y) 아래에 있는 사진의 그리드 번호. 없으면 null. */
    internal fun flatIndexAt(x: Float, y: Float): Int? {
        val ad = adapter() ?: return null
        if (ad.count == 0) return null
        val total = ad.flatPhotos.size
        if (total == 0) return null

        var pos = listView.pointToPosition(x.toInt(), y.toInt())
        if (pos == ListView.INVALID_POSITION) {
            val first = listView.firstVisiblePosition
            val last = listView.lastVisiblePosition
            if (first == ListView.INVALID_POSITION || last == ListView.INVALID_POSITION) return null
            // 목록 바깥(위/아래 여백)이면 가장 가까운 끝 줄로 붙인다.
            pos = if (y < 0f) first else last
        }

        if (ad.photoCountAt(pos) == 0) {
            // 날짜/폴더 머리글 줄 — 손가락이 가는 쪽의 가까운 사진 줄을 쓴다.
            val rowView = listView.getChildAt(pos - listView.firstVisiblePosition)
            val downward = rowView == null || y >= rowView.top + rowView.height / 2f
            val found = nearestPhotoRow(ad, pos, downward) ?: return null
            pos = found
        }

        val start = ad.flatStartAt(pos)
        if (start < 0) return null
        val count = ad.photoCountAt(pos)
        val rowView = listView.getChildAt(pos - listView.firstVisiblePosition) as? ViewGroup
            ?: return (start + count - 1).coerceAtMost(total - 1)

        var best = 0
        var bestDist = Float.MAX_VALUE
        for (i in 0 until minOf(count, rowView.childCount)) {
            val c = rowView.getChildAt(i)
            val center = rowView.left + c.left + c.width / 2f
            val d = abs(center - x)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return (start + best).coerceIn(0, total - 1)
    }

    private fun nearestPhotoRow(ad: GalleryListAdapter, from: Int, downward: Boolean): Int? {
        var i = if (downward) from + 1 else from - 1
        while (i in 0 until ad.count) {
            if (ad.photoCountAt(i) > 0) return i
            i += if (downward) 1 else -1
        }
        return null
    }
}
