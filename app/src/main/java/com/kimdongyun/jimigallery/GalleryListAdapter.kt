package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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
    private val onLongClick: (PhotoInfo) -> Unit
) : BaseAdapter() {

    sealed class Row {
        data class Header(val title: String, val subtitle: String) : Row()
        data class PhotoRow(val photos: List<PhotoInfo>) : Row()
    }

    var rows: List<Row> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    val selected = LinkedHashSet<Long>()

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
            setBackgroundColor(Color.parseColor("#F1F5F9"))
        }
        group.removeAllViews()
        group.addView(TextView(ctx).apply {
            text = row.title
            textSize = 20f
            setTextColor(Color.parseColor("#0B1220"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        if (row.subtitle.isNotBlank()) {
            group.addView(TextView(ctx).apply {
                text = row.subtitle
                textSize = 15f
                setTextColor(Color.parseColor("#475569"))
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

    private fun cellView(p: PhotoInfo): View {
        val cell = FrameLayout(ctx)
        cell.layoutParams = LinearLayout.LayoutParams(cellPx, cellPx).apply {
            weight = 1f
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
        val iv = ImageView(ctx)
        iv.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setBackgroundColor(Color.parseColor("#E2E8F0"))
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

        if (selected.contains(p.id)) {
            cell.setBackgroundColor(Color.parseColor("#2563EB"))
            cell.addView(TextView(ctx).apply {
                text = "✓"
                setTextColor(Color.WHITE)
                textSize = 28f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                )
            })
        }
        cell.setOnClickListener { onClick(p) }
        cell.setOnLongClickListener { onLongClick(p); true }
        return cell
    }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}
