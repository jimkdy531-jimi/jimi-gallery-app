package com.kimdongyun.jimigallery

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.kimdongyun.jimigallery.core.CropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import kotlin.math.abs

/**
 * v2.1.0 사진 편집 화면 검증.
 * - 뷰어 아래 편집 버튼에서 열리는 편집 화면 구성(회전·반전·자르기·색 조절·저장)
 * - 자르기 비율 선택과 적용, 자르기 사각형 끌기
 * - 글씨 2배 배율에서도 도구 줄·버튼이 잘리지 않는지
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PhotoEditorUiTest {

    private lateinit var imageFile: File

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        val dir = RuntimeEnvironment.getApplication().cacheDir
        imageFile = File(dir, "edit-source.jpg").apply {
            // 내용은 중요하지 않다 — Robolectric 은 그림을 흉내 낸 비트맵을 돌려준다.
            writeBytes(ByteArray(64) { it.toByte() })
        }
    }

    private fun open(): PhotoEditorActivity {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoEditorActivity::class.java).apply {
            putExtra(PhotoEditorActivity.EXTRA_URI, Uri.fromFile(imageFile).toString())
            putExtra(PhotoEditorActivity.EXTRA_NAME, "IMG_2025.jpg")
            putExtra(PhotoEditorActivity.EXTRA_REL, "DCIM/가족/")
            putExtra(PhotoEditorActivity.EXTRA_TAKEN, 1_700_000_000_000L)
            putExtra(PhotoEditorActivity.EXTRA_ID, 77L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val a = Robolectric.buildActivity(PhotoEditorActivity::class.java, intent).setup().get()
        // 사진 읽기는 백그라운드 스레드에서 끝난다 — 화면이 준비될 때까지 잠깐 돌린다.
        for (i in 0 until 40) {
            ShadowLooper.idleMainLooper()
            if (findText(a.window.decorView, "자르기") != null) break
            Thread.sleep(25)
            ShadowLooper.idleMainLooper()
        }
        return a
    }

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) v.text?.toString()?.let { out.add(it) }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun findText(root: View, label: String): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE && root.text.toString() == label) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findText(root.getChildAt(i), label)?.let { return it }
        return null
    }

    private fun layout(a: PhotoEditorActivity, w: Int = 1080, h: Int = 2400) {
        val decor = a.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, w, h)
    }

    private fun textHeight(tv: TextView): Int {
        val fm = tv.paint.fontMetricsInt
        return fm.descent - fm.ascent
    }

    @Test
    fun editorShowsEveryToolAndSave() {
        val a = open()
        val all = texts(a.window.decorView)
        for (label in listOf("사진 편집", "왼쪽 회전", "오른쪽 회전", "좌우 반전", "자르기", "밝기·대비·채도", "저장")) {
            assertTrue("편집 화면에 '$label' 이 있어야 합니다: $all", all.contains(label))
        }
    }

    @Test
    fun cropPanelOffersRatiosAndApplies() {
        val a = open()
        findText(a.window.decorView, "자르기")!!.performClick()
        val panel = texts(a.window.decorView)
        for (label in listOf("자유", "1:1", "4:3", "16:9", "자르기 적용")) {
            assertTrue("자르기 비율 '$label': $panel", panel.contains(label))
        }
        findText(a.window.decorView, "1:1")!!.performClick()
        findText(a.window.decorView, "자르기 적용")!!.performClick()
        val back = texts(a.window.decorView)
        assertTrue("적용 뒤 도구 줄로 돌아와야 합니다: $back", back.contains("밝기·대비·채도"))
        assertTrue("자르기 버튼이 다시 보여야 합니다: $back", back.contains("자르기"))
    }

    @Test
    fun adjustPanelHasThreeSliders() {
        val a = open()
        findText(a.window.decorView, "밝기·대비·채도")!!.performClick()
        val panel = texts(a.window.decorView)
        for (label in listOf("밝기", "대비", "채도", "적용")) {
            assertTrue("색 조절 '$label': $panel", panel.contains(label))
        }
    }

    @Test
    fun rotationAndFlipDoNotCrashWithoutTouchingSource() {
        val a = open()
        findText(a.window.decorView, "오른쪽 회전")!!.performClick()
        findText(a.window.decorView, "좌우 반전")!!.performClick()
        findText(a.window.decorView, "왼쪽 회전")!!.performClick()
        assertNotNull(findText(a.window.decorView, "저장"))
    }

    /** 글씨 2배에서도 도구 이름·저장 버튼이 잘리지 않고 화면 안에 들어온다. */
    @Test
    fun largeFontKeepsToolbarReadable() {
        val app = RuntimeEnvironment.getApplication()
        val cfg = Configuration(app.resources.configuration)
        cfg.fontScale = 2f
        app.resources.updateConfiguration(cfg, app.resources.displayMetrics)
        try {
            val a = open()
            layout(a)
            for (label in listOf("왼쪽 회전", "자르기", "밝기·대비·채도")) {
                val tv = findText(a.window.decorView, label)
                assertNotNull("$label 이 있어야 합니다", tv)
                assertTrue("'$label' 줄 높이(${tv!!.height})가 글자 높이(${textHeight(tv)})보다 커야 합니다",
                    tv.height >= textHeight(tv))
            }
            val save = findText(a.window.decorView, "저장")!!
            assertTrue("저장 버튼 높이", save.height >= textHeight(save))
            val loc = IntArray(2)
            save.getLocationInWindow(loc)
            assertTrue("저장 버튼이 화면 안에: ${loc[0]}+${save.width}", loc[0] + save.width <= 1080)

            findText(a.window.decorView, "자르기")!!.performClick()
            layout(a)
            val free = findText(a.window.decorView, "자유")!!
            free.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            assertTrue("자유 칩 높이(${free.measuredHeight})", free.measuredHeight >= textHeight(free))
        } finally {
            cfg.fontScale = 1f
            app.resources.updateConfiguration(cfg, app.resources.displayMetrics)
        }
    }

    // ------------------------------------------------------------ 자르기 사각형
    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = 1f
            size = 1f
        })
        val e = MotionEvent.obtain(0L, System.currentTimeMillis(), action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun cropView(): CropOverlayView {
        val v = CropOverlayView(RuntimeEnvironment.getApplication())
        v.imageWidth = 1000
        v.imageHeight = 1000
        v.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 1000, 1000)
        v.setCrop(CropRect.FULL)
        return v
    }

    @Test
    fun draggingInsideMovesCropAndResizingChangesIt() {
        val v = cropView()
        // 안쪽을 끌면 통째로 움직이고 크기는 그대로.
        touch(v, MotionEvent.ACTION_DOWN, 500f, 500f)
        touch(v, MotionEvent.ACTION_MOVE, 600f, 500f)
        touch(v, MotionEvent.ACTION_UP, 600f, 500f)
        assertEquals("크기 유지", 1f, v.crop.width, 0.001f)
        assertTrue("오른쪽으로는 더 못 갑니다(이미 꽉 찼음)", v.crop.left >= 0f)

        // 오른쪽 아래 손잡이를 끌면 작아진다.
        v.setCrop(CropRect.FULL)
        touch(v, MotionEvent.ACTION_DOWN, 1000f, 1000f)
        touch(v, MotionEvent.ACTION_MOVE, 700f, 700f)
        touch(v, MotionEvent.ACTION_UP, 700f, 700f)
        assertTrue("오른쪽 아래가 당겨져야 합니다: ${v.crop}", v.crop.right < 0.8f)
        assertTrue(v.crop.bottom < 0.8f)
    }

    @Test
    fun aspectChoiceKeepsRatioWhileResizing() {
        val v = cropView()
        v.setAspect(1f)
        assertEquals(1f, v.crop.width, 0.001f)
        assertEquals(1f, v.crop.height, 0.001f)

        // 위쪽 변을 아래로 끌어도 1:1 을 유지한다.
        val img = v.imageRect()!!
        val topMidX = img.left + ((v.crop.left + v.crop.right) / 2f) * img.width()
        val topY = img.top + v.crop.top * img.height()
        touch(v, MotionEvent.ACTION_DOWN, topMidX, topY)
        touch(v, MotionEvent.ACTION_MOVE, topMidX, topY + 150f)
        touch(v, MotionEvent.ACTION_UP, topMidX, topY + 150f)
        assertTrue("비율 유지: ${v.crop.width} vs ${v.crop.height}",
            abs(v.crop.width - v.crop.height) < 0.01f)
        assertTrue("작아져야 합니다", v.crop.width < 1f)
    }

    @Test
    fun cropRectStaysInsideThePhoto() {
        val v = cropView()
        touch(v, MotionEvent.ACTION_DOWN, 500f, 500f)
        touch(v, MotionEvent.ACTION_MOVE, 5000f, 5000f)
        touch(v, MotionEvent.ACTION_UP, 5000f, 5000f)
        assertTrue(v.crop.left >= 0f && v.crop.top >= 0f)
        assertTrue(v.crop.right <= 1f && v.crop.bottom <= 1f)
        assertEquals(1f, v.crop.width, 0.001f)
    }
}
