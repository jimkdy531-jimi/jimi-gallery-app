package com.kimdongyun.jimigallery

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.kimdongyun.jimigallery.core.PhotoInfo

/**
 * 날짜별·폴더별 묶음(제목 줄 + 사진 3장 줄)을 한 목록으로 보여 주는 어댑터.
 * 큰 글씨 제목, 선택 표시, 중요(★) 표시를 지원한다.
 */
class GalleryListAdapter(
    private val ctx: Context,
    private val thumbs: ThumbCache,
    private val prefs: AppPrefs,
    private val cellPx: Int,
    private val onClick: (PhotoInfo) -> Unit,
    private val onLongClick: (PhotoInfo) -> Unit,
    /** v1.0.6: 드래그 다중 선택. null 이면 예전처럼 길게 누르기만 한다. */
    private val dragTouch: ((View, MotionEvent) -> Boolean)? = null
) : BaseAdapter() {

    sealed class Row {
        data class Header(val title: String, val subtitle: String) : Row()
        data class PhotoRow(val photos: List<PhotoInfo>) : Row()
    }

    var rows: List<Row> = emptyList()
        set(value) {
            field = value
            val prefix = IntArray(value.size + 1)
            for (i in value.indices) {
                prefix[i + 1] = prefix[i] + ((value[i] as? Row.PhotoRow)?.photos?.size ?: 0)
            }
            photoPrefix = prefix
            flatPhotos = value.filterIsInstance<Row.PhotoRow>().flatMap { it.photos }
            notifyDataSetChanged()
        }

    /** 줄별 사진 수 누적(photoPrefix[줄 번호] = 그 줄 앞까지의 사진 수). */
    private var photoPrefix: IntArray = IntArray(1)

    /** 화면에 보이는 사진을 그리드 순서(왼쪽→오른쪽, 위→아래)로 편 목록. */
    var flatPhotos: List<PhotoInfo> = emptyList()
        private set

    /** 줄 번호(pos)가 담은 사진 수(머리글 줄은 0). */
    fun photoCountAt(position: Int): Int =
        (rows.getOrNull(position) as? Row.PhotoRow)?.photos?.size ?: 0

    /** 줄 번호(pos)의 첫 사진이 갖는 그리드 번호(머리글 줄은 -1). */
    fun flatStartAt(position: Int): Int {
        if (position !in rows.indices) return -1
        return if (rows[position] is Row.PhotoRow) photoPrefix[position] else -1
    }

    val selected = LinkedHashSet<Long>()

    /** 선택을 통째로 바꾼다(전체 선택·드래그 범위). */
    fun setSelection(ids: Collection<Long>) {
        selected.clear()
        selected.addAll(ids)
        notifyDataSetChanged()
    }

    fun toggleSelection(p: PhotoInfo) {
        if (!selected.add(p.id)) selected.remove(p.id)
        notifyDataSetChanged()
    }

    fun clearSelection() {
        selected.clear()
        notifyDataSetChanged()
    }

    fun photoAt(position: Int): PhotoInfo? = (rows.getOrNull(position) as? Row.PhotoRow)?.photos?.firstOrNull()

    override fun getCount(): Int = rows.size
    override fun getItem(position: Int): Any = rows[position]
    override fun getItemId(position: Int): Long = position.toLong()
    override fun getViewTypeCount(): Int = 2
    override fun getItemViewType(position: Int): Int = if (rows[position] is Row.Header) 0 else 1
    override fun isEnabled(position: Int): Boolean = rows[position] is Row.PhotoRow

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        return when (val row = rows[position]) {
            is Row.Header -> headerView(row, convertView)
            is Row.PhotoRow -> photoRowView(row, convertView)
        }
    }

    private fun headerView(row: Row.Header, convertView: View?): View {
        val group = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(6))
            setBackgroundColor(Palette.BG)
        }
        group.removeAllViews()
        group.addView(TextView(ctx).apply {
            text = row.title
            textSize = 19f
            setTextColor(Palette.TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        if (row.subtitle.isNotBlank()) {
            group.addView(TextView(ctx).apply {
                text = row.subtitle
                textSize = 14f
                setTextColor(Palette.SUB)
                setPadding(0, dp(2), 0, 0)
            })
        }
        return group
    }

    private fun photoRowView(row: Row.PhotoRow, convertView: View?): View {
        val strip = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(3), dp(6), dp(3))
        }
        strip.removeAllViews()
        for (i in 0 until 3) {
            val p = row.photos.getOrNull(i)
            if (p == null) {
                strip.addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(cellPx, cellPx).apply { weight = 1f }
                })
            } else {
                strip.addView(cellView(p))
            }
        }
        return strip
    }

    // 길게 누르기/드래그는 터치 리스너에서 처리하지만, 짧은 탭은 그대로 클릭 리스너로 넘긴다.
    @SuppressLint("ClickableViewAccessibility")
    private fun cellView(p: PhotoInfo): View {
        val cell = FrameLayout(ctx)
        cell.layoutParams = LinearLayout.LayoutParams(cellPx, cellPx).apply {
            weight = 1f
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
        val iv = ImageView(ctx)
        iv.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setBackgroundColor(Palette.CARD_2)
        iv.contentDescription = p.name
        cell.addView(iv)
        thumbs.load(p, cellPx) { bmp: Bitmap? ->
            if (bmp != null) iv.setImageBitmap(bmp) else iv.setImageDrawable(null)
        }

        if (prefs.isImportant(p.id)) {
            cell.addView(TextView(ctx).apply {
                text = "★"
                setTextColor(Color.parseColor("#FFC53D"))
                textSize = 18f
                setShadowLayer(3f, 0f, 1f, Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.TOP or Gravity.END; topMargin = dp(2); rightMargin = dp(6) }
            })
        }

        // 선택 표시는 처음부터 넣어 두고 투명도만 바꾼다.
        // 드래그 중에 뷰를 더하거나 빼면 목록이 다시 배치되어 손가락 밑 칸이 사라진다.
        val mark = selectionOverlay(selected.contains(p.id))
        cell.addView(mark)
        cell.setTag(R.id.selectOverlay, mark)
        cell.setOnClickListener { onClick(p) }
        val drag = dragTouch
        if (drag != null) {
            // 길게 누르기·드래그는 GridDragSelector 가 한 곳에서 처리한다(스크롤과 충돌 방지).
            cell.setOnTouchListener { v, e -> drag(v, e) }
        } else {
            cell.setOnLongClickListener { onLongClick(p); true }
        }
        return cell
    }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** 선택 표시(파란 바탕 + ✓) 한 겹. 처음부터 칸 위에 깔아 두고 투명도로 켜고 끈다. */
    private fun selectionOverlay(on: Boolean): View {
        val mark = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Palette.ACCENT)
            alpha = if (on) 1f else 0f
            isClickable = false
        }
        mark.addView(TextView(ctx).apply {
            text = "✓"
            setTextColor(Color.WHITE)
            textSize = 28f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        })
        mark.contentDescription = if (on) "선택됨" else "선택 안 됨"
        return mark
    }

    /** 칸 하나의 선택 표시만 켜고 끈다(배치를 다시 하지 않아 드래그가 끊기지 않는다). */
    private fun applySelectionToCell(cell: FrameLayout, on: Boolean) {
        val mark = cell.getTag(R.id.selectOverlay) as? View ?: return
        mark.alpha = if (on) 1f else 0f
    }

    /** 지금 화면에 보이는 칸의 선택 표시를 선택 목록에 맞춰 다시 칠한다(드래그 중 사용). */
    fun refreshVisibleSelection(listView: ListView) {
        for (i in 0 until listView.childCount) {
            val pos = listView.firstVisiblePosition + i
            val row = rows.getOrNull(pos) as? Row.PhotoRow ?: continue
            val strip = listView.getChildAt(i) as? ViewGroup ?: continue
            for (c in 0 until minOf(strip.childCount, row.photos.size)) {
                val cell = strip.getChildAt(c) as? FrameLayout ?: continue
                applySelectionToCell(cell, selected.contains(row.photos[c].id))
            }
        }
    }
}
