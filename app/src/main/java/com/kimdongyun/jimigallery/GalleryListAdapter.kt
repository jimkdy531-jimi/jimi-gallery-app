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
import android.widget.AbsListView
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
 * 사진 그리드 어댑터 v2.2.1.
 *
 * - 머리글 줄(오늘 / 어제 / 2026년 11월 …) + 사진 줄을 한 목록으로 그린다.
 * - 열 수(3·4·5)를 바꿀 수 있고, 칸 사이는 2dp 로 촘촘하다.
 * - 동영상은 재생 표시 + 길이, 즐겨찾기는 ★, 선택은 파란 표시 + ✓.
 * - v1.0.6 드래그 다중 선택([dragTouch])을 그대로 지원한다.
 * - v2.2.1 — 스크롤 떨림·버벅임 수정:
 *   ① 대표 사진 배너(최근 항목)를 [Row.Hero] 로 **목록의 첫 줄**에 넣는다.
 *      (예전에는 목록 밖에서 스크롤에 따라 감췄다 펼쳤다 해서 목록 높이가 바뀌며 튀었다)
 *   ② 사진 칸 뷰를 매번 새로 만들지 않고 **그대로 다시 쓴다**(재활용). 스크롤 프레임마다
 *      FrameLayout·ImageView·GradientDrawable 을 수십 개씩 만들던 것이 버벅임의 큰 원인이었다.
 *   ③ 즐겨찾기 목록을 한 번만 읽어 둔다(칸마다 SharedPreferences 문자열을 쪼개지 않는다).
 */
class GalleryListAdapter(
    private val ctx: Context,
    private val thumbs: ThumbCache,
    private val prefs: AppPrefs,
    private var cellPx: Int,
    private val onClick: (PhotoInfo) -> Unit,
    private val onLongClick: (PhotoInfo) -> Unit,
    private val dragTouch: ((View, MotionEvent) -> Boolean)? = null,
    /** v2.2.0 — 칸 오른쪽 아래 ⤢(크게 보기). 선택 중에도 누를 수 있다. */
    private val onExpand: ((PhotoInfo) -> Unit)? = null
) : BaseAdapter() {

    sealed class Row {
        data class Header(val title: String, val subtitle: String) : Row()
        data class PhotoRow(val photos: List<PhotoInfo>) : Row()

        /**
         * 사진 탭 맨 위 대표 사진 배너(`최근 항목`).
         * v2.2.1 — 목록의 첫 줄로 넣어 스크롤과 함께 자연스럽게 올라간다.
         */
        object Hero : Row()
    }

    /** 지금 그리드의 열 수. */
    var columns: Int = 3

    /** 목록 첫 줄에 넣을 대표 사진 배너(없으면 null). */
    var hero: View? = null
        set(value) {
            if (field === value) return
            field = value
            notifyDataSetChanged()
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
            favCache = null
            notifyDataSetChanged()
        }

    /** 줄별 사진 수 누적(photoPrefix[줄 번호] = 그 줄 앞까지의 사진 수). */
    private var photoPrefix: IntArray = IntArray(1)

    /** 화면에 보이는 사진을 그리드 순서(왼쪽→오른쪽, 위→아래)로 편 목록. */
    var flatPhotos: List<PhotoInfo> = emptyList()
        private set

    /** 즐겨찾기 번호 — 칸을 그릴 때마다 설정을 다시 읽지 않도록 한 번만 만든다. */
    private var favCache: Set<Long>? = null

    private fun favorites(): Set<Long> = favCache ?: prefs.favoriteLongIds().also { favCache = it }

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

    /** 즐겨찾기가 바뀌었을 때 다음 그리기에서 다시 읽게 한다. */
    fun invalidateFavorites() {
        favCache = null
    }

    override fun getCount(): Int = rows.size
    override fun getItem(position: Int): Any = rows[position]
    override fun getItemId(position: Int): Long = position.toLong()
    override fun getViewTypeCount(): Int = 3
    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is Row.Header -> TYPE_HEADER
        is Row.PhotoRow -> TYPE_PHOTO
        Row.Hero -> TYPE_HERO
    }

    override fun isEnabled(position: Int): Boolean = rows[position] !is Row.Header

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        return when (val row = rows[position]) {
            is Row.Header -> headerView(row, convertView)
            is Row.PhotoRow -> photoRowView(row, convertView)
            Row.Hero -> heroRowView(convertView)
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

    /** 대표 사진 배너 줄 — 배너 뷰 자체는 [hero] 하나뿐이라 그대로 담아 준다. */
    private fun heroRowView(convertView: View?): View {
        val host = (convertView as? FrameLayout) ?: FrameLayout(ctx).apply {
            layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(4))
        }
        val card = hero
        if (card != null && card.parent !== host) {
            (card.parent as? ViewGroup)?.removeView(card)
            host.addView(card, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        return host
    }

    /**
     * 사진 한 줄. v2.2.1 — 칸 뷰를 새로 만들지 않고 재활용한다.
     * (스크롤할 때마다 칸마다 뷰 6~7개를 만들던 것이 버벅임의 가장 큰 원인이었다)
     */
    private fun photoRowView(row: Row.PhotoRow, convertView: View?): View {
        val strip = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ctx.dp(1), 0, ctx.dp(1), 0)
        }
        while (strip.childCount > columns) strip.removeViewAt(strip.childCount - 1)
        while (strip.childCount < columns) strip.addView(createCell())
        for (i in 0 until columns) {
            val cell = strip.getChildAt(i) as FrameLayout
            val lp = cell.layoutParams as? LinearLayout.LayoutParams
            if (lp == null || lp.width != cellPx || lp.height != cellPx) {
                cell.layoutParams = LinearLayout.LayoutParams(cellPx, cellPx).apply {
                    setMargins(ctx.dp(1), ctx.dp(1), ctx.dp(1), ctx.dp(1))
                }
            }
            bindCell(cell, row.photos.getOrNull(i))
        }
        return strip
    }

    /** 스크롤 중 다시 그릴 때 쓰는 칸 뷰의 부품들. */
    private class CellHolder(
        val cell: FrameLayout,
        val thumb: ImageView,
        val play: ImageView,
        val duration: TextView,
        val heart: ImageView,
        val expand: FrameLayout,
        val overlay: View,
        val circle: FrameLayout,
        val check: ImageView
    ) {
        var photo: PhotoInfo? = null
        var thumbKey: String? = null
    }

    /**
     * 칸 뷰 한 벌을 만든다. 부품은 순서를 고정해 두고, 값만 바꿔 다시 쓴다
     * (칸 안에서 뷰를 넣었다 뺐다 하면 그때마다 배치를 다시 계산해 스크롤이 끊긴다).
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun createCell(): FrameLayout {
        val cell = FrameLayout(ctx)
        cell.layoutParams = LinearLayout.LayoutParams(cellPx, cellPx).apply {
            setMargins(ctx.dp(1), ctx.dp(1), ctx.dp(1), ctx.dp(1))
        }
        cell.background = roundedBackground(Palette.SURFACE_2, ctx.dp(3))
        cell.clipToOutline = true
        cell.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND

        val thumb = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        cell.addView(thumb)

        val play = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.WHITE)
            alpha = 0.9f
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ctx.dp(26), ctx.dp(26)).apply {
                gravity = Gravity.CENTER
            }
        }
        cell.addView(play)

        val duration = TextView(ctx).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                rightMargin = ctx.dp(4)
                bottomMargin = ctx.dp(3)
            }
        }
        cell.addView(duration)

        val heart = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_heart_filled)
            setColorFilter(Palette.STAR)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ctx.dp(15), ctx.dp(15)).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = ctx.dp(4)
                rightMargin = ctx.dp(4)
            }
        }
        cell.addView(heart)

        // v2.2.0 — 오른쪽 아래 ⤢(크게 보기). 선택 중에도 그 사진만 크게 볼 수 있다.
        val expand = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ctx.dp(30), ctx.dp(30)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(0, 0, ctx.dp(3), ctx.dp(3))
            }
            background = roundedBackground(Color.parseColor("#66000000"), ctx.dp(9))
            isClickable = true
            contentDescription = "크게 보기"
            visibility = View.GONE
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_expand)
                setColorFilter(Color.WHITE)
                setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                )
            })
        }
        expand.id = R.id.expandButton
        cell.addView(expand)

        // 선택 표시는 처음부터 넣어 두고 투명도만 바꾼다(드래그 중 배치가 바뀌지 않게).
        val overlay = selectionOverlay(false)
        cell.addView(overlay)
        cell.setTag(R.id.selectOverlay, overlay)
        val circle = selectionCircle(false)
        cell.addView(circle, FrameLayout.LayoutParams(ctx.dp(28), ctx.dp(28)).apply {
            gravity = Gravity.TOP or Gravity.START
            setMargins(ctx.dp(5), ctx.dp(5), 0, 0)
        })
        cell.setTag(R.id.selectCircle, circle)

        val holder = CellHolder(
            cell = cell,
            thumb = thumb,
            play = play,
            duration = duration,
            heart = heart,
            expand = expand,
            overlay = overlay,
            circle = circle,
            check = circle.getChildAt(0) as ImageView
        )
        cell.tag = holder

        // 리스너는 칸을 만들 때 한 번만 단다(다시 그릴 때마다 새로 만들지 않는다).
        cell.setOnClickListener {
            holder.photo?.let(onClick)
        }
        expand.setOnClickListener {
            holder.photo?.let { p -> onExpand?.invoke(p) }
        }
        val drag = dragTouch
        if (drag != null) {
            cell.setOnTouchListener { v, e ->
                // 빈칸에서는 드래그 선택을 시작하지 않는다.
                if (holder.photo == null) false else drag(v, e)
            }
        } else {
            cell.setOnLongClickListener {
                holder.photo?.let(onLongClick)
                true
            }
        }
        return cell
    }

    /** 빈칸(마지막 줄의 남는 자리)으로 되돌린다. */
    private fun bindEmpty(holder: CellHolder) {
        holder.photo = null
        holder.thumbKey = null
        holder.thumb.tag = null
        holder.thumb.setImageDrawable(null)
        holder.thumb.visibility = View.INVISIBLE
        holder.play.visibility = View.GONE
        holder.duration.visibility = View.GONE
        holder.heart.visibility = View.GONE
        holder.expand.visibility = View.GONE
        holder.overlay.alpha = 0f
        holder.circle.alpha = 0f
        holder.overlay.visibility = View.VISIBLE
        holder.cell.background = null
        holder.cell.clipToOutline = false
        holder.cell.isClickable = false
        holder.cell.contentDescription = null
    }

    /** 한 칸을 사진에 맞춰 다시 칠한다. */
    @SuppressLint("ClickableViewAccessibility")
    private fun bindCell(cell: FrameLayout, p: PhotoInfo?) {
        val holder = cell.tag as? CellHolder ?: return
        if (p == null) {
            bindEmpty(holder)
            return
        }
        holder.photo = p
        if (cell.background == null) cell.background = roundedBackground(Palette.SURFACE_2, ctx.dp(3))
        cell.clipToOutline = true
        cell.isClickable = true
        cell.contentDescription = p.name
        holder.thumb.visibility = View.VISIBLE

        val key = thumbs.keyOf(p, cellPx)
        if (holder.thumbKey != key) {
            holder.thumbKey = key
            holder.thumb.tag = key
            val cached = thumbs.cached(p, cellPx)
            if (cached != null) {
                holder.thumb.setImageBitmap(cached)
            } else {
                holder.thumb.setImageDrawable(null)
                thumbs.load(p, cellPx) { bmp: Bitmap? ->
                    // 그 사이 이 칸이 다른 사진으로 바뀌었으면 버린다(사진이 뒤섞이지 않게).
                    if (holder.thumb.tag == key) {
                        if (bmp != null) holder.thumb.setImageBitmap(bmp) else holder.thumb.setImageDrawable(null)
                    }
                }
            }
        }

        if (p.isVideo) {
            holder.play.visibility = View.VISIBLE
            val dur = com.kimdongyun.jimigallery.core.ExifText.duration(p.durationMs)
            if (dur != null) {
                holder.duration.text = dur
                holder.duration.visibility = View.VISIBLE
            } else {
                holder.duration.visibility = View.GONE
            }
        } else {
            holder.play.visibility = View.GONE
            holder.duration.visibility = View.GONE
        }

        holder.heart.visibility = if (favorites().contains(p.id)) View.VISIBLE else View.GONE
        holder.expand.visibility = if (onExpand != null) View.VISIBLE else View.GONE

        // 선택 표시 — 칸 배경·동그라미만 바꾼다(뷰를 넣고 빼지 않는다).
        val on = selected.contains(p.id)
        holder.overlay.alpha = if (on) 1f else 0f
        holder.circle.background = circleBackground(on)
        holder.circle.alpha = if (selectionMode) 1f else 0f
        holder.check.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** 선택 바탕(옅은 파란 막). 처음부터 칸 위에 깔아 두고 투명도로 켜고 끈다. */
    private fun selectionOverlay(on: Boolean): View {
        return FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Palette.alpha(Palette.ACCENT, 0.28f))
            alpha = if (on) 1f else 0f
            isClickable = false
        }
    }

    /**
     * 선택 동그라미 — 삼성 갤러리처럼 왼쪽 위에 뜬다.
     * 선택 전에는 흐린 흰 테두리, 선택하면 파란 바탕 + ✓.
     * 선택 모드가 아닐 때는 감춘다(사진이 주인공).
     */
    private fun selectionCircle(on: Boolean): FrameLayout {
        val circle = FrameLayout(ctx).apply {
            isClickable = false
            background = circleBackground(on)
            alpha = if (selectionMode) 1f else 0f
        }
        circle.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_check)
            setColorFilter(Color.WHITE)
            setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = if (on) View.VISIBLE else View.GONE
        })
        return circle
    }

    private fun circleBackground(on: Boolean): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            if (on) {
                setColor(Palette.ACCENT)
                setStroke(ctx.dp(1), Color.WHITE)
            } else {
                setColor(Color.parseColor("#40000000"))
                setStroke(ctx.dp(2), Color.WHITE)
            }
        }

    /** 선택 모드인가(하나라도 골랐거나 드래그 중). */
    private val selectionMode: Boolean get() = selected.isNotEmpty()

    private fun applySelectionToCell(cell: FrameLayout, on: Boolean) {
        val holder = cell.tag as? CellHolder
        if (holder != null) {
            holder.overlay.alpha = if (on) 1f else 0f
            holder.circle.background = circleBackground(on)
            holder.circle.alpha = if (selectionMode) 1f else 0f
            holder.check.visibility = if (on) View.VISIBLE else View.GONE
            return
        }
        val mark = cell.getTag(R.id.selectOverlay) as? View
        mark?.alpha = if (on) 1f else 0f
        val circle = cell.getTag(R.id.selectCircle) as? FrameLayout ?: return
        circle.background = circleBackground(on)
        circle.alpha = if (selectionMode) 1f else 0f
        (circle.getChildAt(0) as? ImageView)?.visibility = if (on) View.VISIBLE else View.GONE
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
        private const val TYPE_HEADER = 0
        private const val TYPE_PHOTO = 1
        private const val TYPE_HERO = 2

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
