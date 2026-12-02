package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.kimdongyun.jimigallery.core.PhotoInfo
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * v2.2.5 — 사진 크게 보기의 한 장 한 장(페이지).
 *
 * 예전에는 `ZoomImageView` 하나에 비트맵을 갈아 끼워, 좌우로 넘길 때마다 새로 디코딩하며
 * 깜빡였고 옆 사진이 따라 넘어오는 움직임도 없었다. 이제 사진마다 자기 페이지와 자기
 * `ZoomImageView` 를 갖고, `ViewPager2` 가 그 페이지들을 손가락에 붙여 밀어 준다.
 * 앞뒤 한 장은 미리 만들어 디코딩해 두므로(offscreenPageLimit = 1 + [PhotoPageImages])
 * 미는 동안 기다리지 않는다.
 *
 * 확대 상태는 페이지마다 따로다 — 확대한 사진에서 옆으로 밀면 페이지가 넘어가지 않도록
 * 부르는 쪽([PhotoActivity])이 `onZoomChanged` 로 Pager 스와이프를 잠근다.
 */
class PhotoPagerAdapter(
    private val ctx: Context,
    private val images: PhotoPageImages
) : RecyclerView.Adapter<PhotoPagerAdapter.Holder>() {

    /** 화면에 보여 줄 사진 목록(부르는 쪽이 [submit] 으로 갈아 끼운다). */
    var items: List<PhotoInfo> = emptyList()
        private set

    /** 화면 채우기(center-crop) 상태 — 새 페이지에도 그대로 적용한다. */
    var fillMode: Boolean = false
        private set

    /** 지금 화면의 사진만 이 각도로 돌려 보여 준다(파일은 그대로). */
    var rotatePosition: Int = -1
    var rotateDegrees: Int = 0

    var onTap: ((Int) -> Unit)? = null
    var onSwipe: ((Int, Float, Float) -> Boolean)? = null
    var onDismissDrag: ((Int, Float) -> Unit)? = null
    var onDismissEnd: ((Int, Float) -> Unit)? = null
    var onZoomChanged: ((Int, Float) -> Unit)? = null
    /** 사진을 열지 못했을 때(0 이면 알리지 않는다). */
    var onImageFailed: ((Int) -> Unit)? = null

    private val holders = HashMap<Int, Holder>()
    private val main = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "jimi-photo-page").apply { isDaemon = true }
    }

    class Holder(
        val page: FrameLayout,
        val zoom: ZoomImageView,
        val plate: View
    ) : RecyclerView.ViewHolder(page) {
        /** 지금 이 홀더가 보여 주는 자리(재사용될 때 바뀐다). */
        var slot: Int = -1
    }

    init {
        setHasStableIds(false)
    }

    /**
     * 목록을 갈아 끼운다(편집·삭제 뒤).
     * 한 장씩 맞추는 DiffUtil 보다 통째로 다시 그리는 편이 낫다 — 사진은 바뀐 자리만 그리는 것보다
     * 한 번에 다시 맞추는 쪽이 깜빡임이 적고, 이런 일은 저장 직후 한 번뿐이다.
     */
    @android.annotation.SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<PhotoInfo>) {
        items = list
        holders.clear()
        notifyDataSetChanged()
    }

    /** 지금 목록의 id 순서 — 목록이 바뀌었는지 비교할 때 쓴다. */
    fun ids(): List<Long> = items.map { it.id }

    /** 지금 그 자리의 ZoomImageView(없으면 null). */
    fun zoomAt(position: Int): ZoomImageView? = holders[position]?.zoom

    /** 화면 채우기 상태를 지금 떠 있는 페이지들에 바로 적용한다. */
    fun setFillMode(value: Boolean) {
        fillMode = value
        for (holder in holders.values) holder.zoom.fillMode = value
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val page = FrameLayout(ctx).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }
        val zoom = ZoomImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            contentDescription = "사진"
        }
        page.addView(zoom)
        val plate = buildVideoPlate()
        page.addView(plate, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        return Holder(page, zoom, plate)
    }

    /** 동영상 자리 — 실제 재생은 PhotoActivity 의 내장 플레이어가 이 위에 올라와 맡는다. */
    private fun buildVideoPlate(): View {
        val plate = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#E6101012"))
            visibility = View.GONE
        }
        val box = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
        }
        box.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.WHITE)
            layoutParams = android.widget.LinearLayout.LayoutParams(dp(54), dp(54))
        })
        box.addView(TextView(ctx).apply {
            text = "동영상"
            textSize = 13f
            setTextColor(Color.parseColor("#B3FFFFFF"))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        plate.addView(box)
        return plate
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val p = items.getOrNull(position) ?: return
        holders[position] = holder
        holder.slot = position
        val isCurrent = position == rotatePosition
        val degrees = if (isCurrent) rotateDegrees else 0

        holder.zoom.fillMode = fillMode
        holder.zoom.onTap = { onTap?.invoke(holder.bindingAdapterPosition) }
        holder.zoom.onSwipe = { dx, dy, _, _ ->
            onSwipe?.invoke(holder.bindingAdapterPosition, dx, dy) == true
        }
        holder.zoom.onDismissDrag = { progress ->
            onDismissDrag?.invoke(holder.bindingAdapterPosition, progress)
        }
        holder.zoom.onDismissEnd = { close ->
            onDismissEnd?.invoke(holder.bindingAdapterPosition, close)
        }
        holder.zoom.onZoomChanged = { scale ->
            onZoomChanged?.invoke(holder.bindingAdapterPosition, scale)
        }

        if (p.isVideo) {
            holder.zoom.visibility = View.GONE
            holder.zoom.setBitmap(null)
            holder.plate.visibility = View.VISIBLE
            return
        }
        holder.zoom.visibility = View.VISIBLE
        holder.plate.visibility = View.GONE
        // 재사용된 자리에 앞 사진이 잠깐 비치지 않게 비운다.
        if (holder.slot != position) holder.zoom.setBitmap(null)

        val cached = images.cached(p, degrees)
        if (cached != null) {
            holder.zoom.setBitmap(cached)
            return
        }
        // 화면을 비워 두지 않도록 이전 사진은 그대로 두고, 새 비트맵이 오면 갈아 끼운다.
        val width = ctx.resources.displayMetrics.widthPixels
        val height = ctx.resources.displayMetrics.heightPixels
        worker.execute {
            val bmp = images.load(ctx, p, width, height, degrees)
            main.post {
                if (holder.bindingAdapterPosition != position) return@post
                if (items.getOrNull(position)?.id != p.id) return@post
                if (bmp == null) {
                    onImageFailed?.invoke(position)
                } else {
                    holder.zoom.setBitmap(bmp)
                }
            }
        }
    }

    override fun onViewRecycled(holder: Holder) {
        super.onViewRecycled(holder)
        // 재사용된 홀더가 옛 자리에 남아 엉뚱한 사진에 손짓을 걸지 않게 지운다.
        if (holders[holder.slot] === holder) holders.remove(holder.slot)
        holder.slot = -1
        holder.zoom.setBitmap(null)
    }

    /** 화면을 닫을 때 스레드를 정리한다. */
    fun close() {
        worker.shutdownNow()
        holders.clear()
    }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}
