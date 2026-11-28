package com.kimdongyun.jimigallery

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.TextUtils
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
import com.kimdongyun.jimigallery.core.MediaGroup
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TextUtil

/**
 * 사진 그리드 어댑터 v2.0.0.
 *
 * - 머리글 줄(오늘 / 어제 / 2026년 11월 …) + 사진 줄을 한 목록으로 그린다.
 * - 열 수(3·4·5)를 바꿀 수 있고, 칸 사이는 2dp 로 촘촘하다.
 * - 동영상은 재생 표시 + 길이, 즐겨찾기는 ★, 선택은 파란 표시 + ✓.
 * - v1.0.6 드래그 다중 선택([dragTouch])을 그대로 지원한다.
 */
class GalleryListAdapter(
    private val ctx: Context,
    private val thumbs: ThumbCache,
    private val prefs: AppPrefs,
    private var cellPx: Int,
    private val onClick: (PhotoInfo) -> Unit,
    private val onLongClick: (PhotoInfo) -> Unit,
    private val dragTouch: ((View, MotionEvent) -> Boolean)? = null
) : BaseAdapter() {

    sealed class Row {
        data class Header(val title: String, val subtitle: String) : Row()
        data class PhotoRow(val photos: List<PhotoInfo>) : Row()
    }

    /** 지금 그리드의 열 수. */
    var columns: Int = 3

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

    fun photoCountAt(position: Int): Int =
        (rows.getOrNull(position) as? Row.PhotoRow)?.photos?.size ?: 0

    fun flatStartAt(position: Int): Int {
        if (position !in rows.indices) return -1
        return if (rows[position] is Row.PhotoRow) photoPrefix[position] else -1
    }

    val selected = LinkedHashSet<Long>()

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

    /** 열 수·칸 크기가 바뀌면 다시 그린다(화면 재구성 없이). */
    fun updateLayout(cols: Int, cellSizePx: Int) {
        columns = cols
        cellPx = cellSizePx
        notifyDataSetChanged()
    }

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

    /**
     * 묶음 머리글 — 왼쪽 큰 제목, 오른쪽 장수·용량. 삼성 갤러리처럼 여백만으로 구분하고
     * 테두리·배경 카드는 쓰지 않는다(사진이 주인공).
     */
    private fun headerView(row: Row.Header, convertView: View?): View {
        val group = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
            setPadding(ctx.dp(6), ctx.dp(14), ctx.dp(6), ctx.dp(6))
        }
        group.removeAllViews()
        val line = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.BOTTOM
            setPadding(ctx.dp(2), 0, ctx.dp(2), 0)
        }
        line.addView(TextView(ctx).apply {
            text = row.title
            textSize = 20f
            setTextColor(Palette.TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            Ui.lineSpacing(this, 1f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (row.subtitle.isNotBlank()) {
            line.addView(TextView(ctx).apply {
                text = row.subtitle
                textSize = 13f
                setTextColor(Palette.SUB_2)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(ctx.dp(8), 0, 0, 0)
            })
        }
        group.addView(line)
        return group
    }

    private fun photoRowView(row: Row.PhotoRow, convertView: View?): View {
        val strip = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ctx.dp(1), 0, ctx.dp(1), 0)
        }
        strip.removeAllViews()
        for (i in 0 until columns) {
            val p = row.photos.getOrNull(i)
            if (p == null) {
                strip.addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(cellPx, cellPx)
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
            setMargins(ctx.dp(1), ctx.dp(1), ctx.dp(1), ctx.dp(1))
        }
        cell.background = roundedBackground(Palette.SURFACE_2, ctx.dp(3))
        cell.clipToOutline = true
        cell.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND

        val iv = ImageView(ctx)
        iv.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.contentDescription = p.name
        cell.addView(iv)
        thumbs.load(p, cellPx) { bmp: Bitmap? ->
            if (bmp != null) iv.setImageBitmap(bmp) else iv.setImageDrawable(null)
        }

        if (p.isVideo) {
            // 동영상: 가운데 재생 표시 + 오른쪽 아래 길이.
            cell.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_play)
                setColorFilter(Color.WHITE)
                alpha = 0.9f
                layoutParams = FrameLayout.LayoutParams(ctx.dp(26), ctx.dp(26)).apply {
                    gravity = Gravity.CENTER
                }
            })
            val dur = com.kimdongyun.jimigallery.core.ExifText.duration(p.durationMs)
            if (dur != null) {
                cell.addView(TextView(ctx).apply {
                    text = dur
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        gravity = Gravity.BOTTOM or Gravity.END
                        rightMargin = ctx.dp(4)
                        bottomMargin = ctx.dp(3)
                    }
                })
            }
        }

        if (prefs.isFavorite(p.id)) {
            cell.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_heart_filled)
                setColorFilter(Palette.STAR)
                layoutParams = FrameLayout.LayoutParams(ctx.dp(15), ctx.dp(15)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = ctx.dp(4)
                    rightMargin = ctx.dp(4)
                }
            })
        }

        // 선택 표시는 처음부터 넣어 두고 투명도만 바꾼다(드래그 중 배치가 바뀌지 않게).
        val mark = selectionOverlay(selected.contains(p.id))
        cell.addView(mark)
        cell.setTag(R.id.selectOverlay, mark)
        cell.setOnClickListener { onClick(p) }
        val drag = dragTouch
        if (drag != null) {
            cell.setOnTouchListener { v, e -> drag(v, e) }
        } else {
            cell.setOnLongClickListener { onLongClick(p); true }
        }
        return cell
    }

    /** 선택 표시(파란 바탕 + ✓) 한 겹. 처음부터 칸 위에 깔아 두고 투명도로 켜고 끈다. */
    private fun selectionOverlay(on: Boolean): View {
        val mark = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Palette.alpha(Palette.ACCENT, 0.55f))
            alpha = if (on) 1f else 0f
            isClickable = false
        }
        mark.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_check)
            setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(ctx.dp(24), ctx.dp(24)).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = ctx.dp(5)
                topMargin = ctx.dp(5)
            }
        })
        mark.contentDescription = if (on) "선택됨" else "선택 안 됨"
        return mark
    }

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

    companion object {
        /** 묶음 목록을 어댑터 줄로 바꾼다. */
        fun toRows(groups: List<MediaGroup>, columns: Int): List<Row> {
            val rows = ArrayList<Row>()
            for (g in groups) {
                rows.add(Row.Header(g.title, MediaGroupingSummary.of(g)))
                for (chunk in g.photos.chunked(columns)) rows.add(Row.PhotoRow(chunk))
            }
            return rows
        }

        /** 사진이 하나도 없을 때 안내 줄. */
        fun emptyRows(): List<Row> = emptyList()
    }
}

private object MediaGroupingSummary {
    fun of(g: MediaGroup): String =
        "${g.photos.size}장 · ${TextUtil.formatBytes(g.photos.sumOf { it.size })}"
}
