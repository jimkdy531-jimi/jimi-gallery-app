package com.kimdongyun.jimigallery

import android.content.Context
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.kimdongyun.jimigallery.core.ExifText

/**
 * 동영상 내장 플레이어 — 재생/일시정지, 탐색 시크바, 음소거, 재생 시간.
 * MediaPlayer + SurfaceView 로 만들어 별도 라이브러리 없이 동작한다.
 */
class VideoPlayerView(context: Context) : FrameLayout(context) {

    private val surface = SurfaceView(context)
    private lateinit var controls: LinearLayout
    private lateinit var playButton: ImageView
    private lateinit var seek: SeekBar
    private lateinit var timeText: TextView
    private lateinit var muteButton: ImageView
    private lateinit var bigPlay: ImageView
    private val handler = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    private var prepared = false
    private var muted = false
    private var duration = 0
    private var pendingUri: Uri? = null
    private var pendingMime: String? = null
    private var controlsVisible = true
    private var released = false

    /** 좌우로 밀면 이전(-1)/다음(1) 사진으로. */
    var onSwipe: ((Float) -> Unit)? = null

    private val gesture = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
        override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.3f &&
                kotlin.math.abs(dx) > context.dp(60) && kotlin.math.abs(vx) > 300
            ) {
                onSwipe?.invoke(if (dx < 0) -1f else 1f)
                return true
            }
            return false
        }

        override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
            setControlsVisible(!controlsVisible)
            return true
        }
    })

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (prepared) {
                runCatching {
                    seek.progress = p.currentPosition
                    timeText.text = "${ExifText.duration(p.currentPosition.toLong())} / ${ExifText.duration(duration.toLong())}"
                }
            }
            handler.postDelayed(this, 400L)
        }
    }

    private val hideControls = Runnable { setControlsVisible(false) }

    init {
        setBackgroundColor(Color.BLACK)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                player?.setDisplay(holder)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })

        // 가운데 큰 재생 버튼
        bigPlay = ImageView(context).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.WHITE)
            alpha = 0.9f
            layoutParams = LayoutParams(context.dp(58), context.dp(58)).apply { gravity = Gravity.CENTER }
            setOnClickListener { togglePlay() }
        }
        addView(bigPlay)

        // 아래 조작 막대
        val ctx = context
        controls = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(14), ctx.dp(8), ctx.dp(14), ctx.dp(14))
            background = verticalGradient(Color.TRANSPARENT, Color.parseColor("#CC000000"))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM
            }
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playButton = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_pause)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(ctx.dp(26), ctx.dp(26))
            setPadding(0, 0, 0, 0)
            contentDescription = "재생·일시정지"
            setOnClickListener { togglePlay() }
        }
        row.addView(playButton, LinearLayout.LayoutParams(ctx.dp(26), ctx.dp(26)).apply { rightMargin = ctx.dp(12) })
        seek = SeekBar(ctx).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(Palette.ACCENT)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(seek)
        timeText = TextView(ctx).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(ctx.dp(10), 0, ctx.dp(8), 0)
            maxLines = 1
            text = "0:00 / 0:00"
        }
        row.addView(timeText)
        muteButton = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_volume)
            setColorFilter(Color.WHITE)
            contentDescription = "음소거"
            layoutParams = LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24))
            setOnClickListener { setMuted(!muted) }
        }
        row.addView(muteButton, LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)).apply { leftMargin = ctx.dp(10) })
        controls.addView(row)
        addView(controls)

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser && prepared) {
                    val p = player ?: return
                    runCatching { p.seekTo((duration * value / 1000f).toInt()) }
                    timeText.text = "${ExifText.duration((duration * value / 1000f).toLong())} / ${ExifText.duration(duration.toLong())}"
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar) {
                handler.removeCallbacks(hideControls)
            }

            override fun onStopTrackingTouch(sb: SeekBar) {
                scheduleHide()
            }
        })

        // 영상 화면을 탭하면 조작 막대를 켜고 끄고, 좌우로 밀면 이전/다음 사진으로 간다.
        surface.setOnTouchListener { _, ev ->
            gesture.onTouchEvent(ev)
            true
        }
    }

    fun open(uri: Uri, mime: String?) {
        release()
        released = false
        pendingUri = uri
        pendingMime = mime
        prepared = false
        duration = 0
        bigPlay.visibility = View.VISIBLE
        bigPlay.setImageResource(R.drawable.ic_play)
        playButton.setImageResource(R.drawable.ic_pause)
        timeText.text = "0:00 / 0:00"
        seek.progress = 0
        seek.isEnabled = false
        val p = MediaPlayer()
        player = p
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build()
        )
        p.setOnPreparedListener { mp ->
            if (released) return@setOnPreparedListener
            prepared = true
            duration = mp.duration.coerceAtLeast(0)
            seek.isEnabled = true
            mp.isLooping = false
            if (muted) mp.setVolume(0f, 0f)
            runCatching { mp.start() }
            bigPlay.visibility = View.GONE
            playButton.setImageResource(R.drawable.ic_pause)
            setControlsVisible(true)
            handler.removeCallbacks(ticker)
            handler.post(ticker)
        }
        p.setOnCompletionListener {
            bigPlay.visibility = View.VISIBLE
            bigPlay.setImageResource(R.drawable.ic_play)
            playButton.setImageResource(R.drawable.ic_play)
            setControlsVisible(true)
            handler.removeCallbacks(hideControls)
        }
        p.setOnErrorListener { _, _, _ ->
            bigPlay.visibility = View.VISIBLE
            bigPlay.setImageResource(R.drawable.ic_play)
            timeText.text = "재생할 수 없습니다"
            true
        }
        try {
            p.setDataSource(context, uri)
            p.setDisplay(surface.holder)
            p.prepareAsync()
        } catch (e: Exception) {
            timeText.text = "동영상을 열 수 없습니다"
        }
    }

    fun pause() {
        runCatching { player?.takeIf { it.isPlaying }?.pause() }
        playButton.setImageResource(R.drawable.ic_play)
        bigPlay.visibility = View.VISIBLE
        bigPlay.setImageResource(R.drawable.ic_play)
        handler.removeCallbacks(ticker)
        setControlsVisible(true)
    }

    fun resumeIfPaused() {
        val p = player ?: return
        if (prepared && !p.isPlaying) {
            runCatching { p.start() }
            playButton.setImageResource(R.drawable.ic_pause)
            bigPlay.visibility = View.GONE
            handler.post(ticker)
        }
    }

    fun togglePlay() {
        val p = player ?: return
        if (!prepared) return
        if (p.isPlaying) {
            p.pause()
            playButton.setImageResource(R.drawable.ic_play)
            bigPlay.visibility = View.VISIBLE
            bigPlay.setImageResource(R.drawable.ic_play)
            handler.removeCallbacks(ticker)
            setControlsVisible(true)
        } else {
            if (duration > 0 && p.currentPosition >= duration - 200) runCatching { p.seekTo(0) }
            runCatching { p.start() }
            playButton.setImageResource(R.drawable.ic_pause)
            bigPlay.visibility = View.GONE
            handler.post(ticker)
            scheduleHide()
        }
    }

    fun setMuted(value: Boolean) {
        muted = value
        player?.setVolume(if (value) 0f else 1f, if (value) 0f else 1f)
        muteButton.setImageResource(if (value) R.drawable.ic_mute else R.drawable.ic_volume)
        muteButton.contentDescription = if (value) "소리 켜기" else "음소거"
        setControlsVisible(true)
    }

    private fun setControlsVisible(visible: Boolean) {
        controlsVisible = visible
        controls.animate().alpha(if (visible) 1f else 0f).setDuration(180L).withEndAction {
            controls.visibility = if (controlsVisible) View.VISIBLE else View.INVISIBLE
        }.start()
        if (visible && (player?.isPlaying == true)) scheduleHide()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, 3200L)
    }

    fun release() {
        released = true
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(hideControls)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        prepared = false
    }
}
