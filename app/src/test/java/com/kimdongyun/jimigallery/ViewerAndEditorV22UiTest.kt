package com.kimdongyun.jimigallery

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.kimdongyun.jimigallery.core.FilterPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowToast
import java.io.File

/**
 * v2.2.0 — 사진 크게 보기(삼성 갤러리 캡처 1번)와 편집 화면의 새 도구.
 * - 위: 원형 뒤로가기 + 오른쪽 알약 캡슐(슬라이드쇼·화면·더보기)
 * - 아래: 5칸 알약(♡ ✎ ⓘ 공유 🗑)
 * - 편집: 필터·글자·그리기·모자이크
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ViewerAndEditorV22UiTest {

    private lateinit var imageFile: File

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        val dir = RuntimeEnvironment.getApplication().cacheDir
        imageFile = File(dir, "viewer-source.jpg").apply { writeBytes(ByteArray(64) { it.toByte() }) }
    }

    private fun findDesc(root: View, desc: String): View? {
        if (root.contentDescription?.toString() == desc) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findDesc(root.getChildAt(i), desc)?.let { return it }
        return null
    }

    private fun findText(root: View, label: String): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE && root.text.toString() == label) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findText(root.getChildAt(i), label)?.let { return it }
        return null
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

    // ------------------------------------------------------------ 사진 크게 보기
    @Test
    fun viewerHasRoundBackAndTopCapsule() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 1L)
            .putExtra("photo_ids", longArrayOf(1L))
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()
        val decor = a.window.decorView

        assertNotNull("왼쪽 원형 뒤로가기", findDesc(decor, "닫기"))
        assertNotNull("슬라이드쇼", findDesc(decor, "슬라이드쇼"))
        assertNotNull("화면 맞춤·채우기", findDesc(decor, "화면 맞춤·채우기"))
        assertNotNull("더보기", findDesc(decor, "더보기"))
    }

    @Test
    fun viewerBottomPillHasFiveActions() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 1L)
            .putExtra("photo_ids", longArrayOf(1L))
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()
        val decor = a.window.decorView
        for (label in listOf("즐겨찾기", "편집", "상세정보", "공유", "휴지통")) {
            assertNotNull("$label 버튼", findDesc(decor, label))
        }
        // 아래 알약 바는 5칸이고 화면 아래쪽에 붙는다.
        var bar: View? = findDesc(decor, "휴지통")
        while (bar != null) {
            val p = bar.parent as? View
            if (p is LinearLayout && p.childCount == 5) {
                bar = p
                break
            }
            bar = p
        }
        assertNotNull("5칸 알약 바", bar)
        assertEquals("5칸 알약", 5, (bar as LinearLayout).childCount)
    }

    @Test
    fun fillToggleChangesScaleMode() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 1L)
            .putExtra("photo_ids", longArrayOf(1L))
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()
        findDesc(a.window.decorView, "화면 맞춤·채우기")!!.performClick()
        assertEquals("화면에 꽉 채웁니다", ShadowToast.getTextOfLatestToast())
        findDesc(a.window.decorView, "화면 맞춤·채우기")!!.performClick()
        assertEquals("사진 전체가 보이게 맞춥니다", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun slideshowStartsAndStops() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 1L)
            .putExtra("photo_ids", longArrayOf(1L))
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()
        // 화면에 사진 한 장을 넣어 둔다(실제 기기에서는 MediaStore 에서 읽어 온다).
        val p = com.kimdongyun.jimigallery.core.PhotoInfo(
            id = 1L,
            uriString = Uri.fromFile(imageFile).toString(),
            name = "IMG_2025.jpg",
            mime = "image/jpeg",
            takenAt = 1_700_000_000_000L,
            modifiedAt = 1_700_000_000_000L,
            size = 1000L,
            width = 100,
            height = 100,
            bucket = "카메라",
            relPath = "DCIM/카메라/"
        )
        val listField = PhotoActivity::class.java.getDeclaredField("list")
        listField.isAccessible = true
        listField.set(a, listOf(p))
        val apply = PhotoActivity::class.java.getDeclaredMethod("applyViewer", Boolean::class.javaPrimitiveType)
        apply.isAccessible = true
        apply.invoke(a, true)
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)

        findDesc(a.window.decorView, "슬라이드쇼")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue("슬라이드쇼 안내: ${ShadowToast.getTextOfLatestToast()}",
            ShadowToast.getTextOfLatestToast()?.startsWith("슬라이드쇼 ·") == true)
        findDesc(a.window.decorView, "슬라이드쇼")!!.performClick()
        assertEquals("슬라이드쇼를 멈췄습니다", ShadowToast.getTextOfLatestToast())
    }

    // ------------------------------------------------------------ 편집(필터·글자·모자이크)
    private fun openEditor(): PhotoEditorActivity {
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
        for (i in 0 until 40) {
            ShadowLooper.idleMainLooper()
            if (findText(a.window.decorView, "필터") != null) break
            Thread.sleep(25)
            ShadowLooper.idleMainLooper()
        }
        return a
    }

    private fun specOf(a: PhotoEditorActivity): com.kimdongyun.jimigallery.core.EditSpec {
        val f = PhotoEditorActivity::class.java.getDeclaredField("spec")
        f.isAccessible = true
        return f.get(a) as com.kimdongyun.jimigallery.core.EditSpec
    }

    @Test
    fun editorHasFourNewTools() {
        val a = openEditor()
        for (label in listOf("필터", "글자", "그리기", "모자이크")) {
            assertNotNull("$label 도구", findText(a.window.decorView, label))
        }
    }

    @Test
    fun filterPanelAppliesMonochrome() {
        val a = openEditor()
        findText(a.window.decorView, "필터")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        val texts = texts(a.window.decorView)
        assertTrue("필터 이름들: $texts", texts.containsAll(listOf("원본", "흑백", "빈티지")))
        findText(a.window.decorView, "흑백")!!.performClick()
        assertEquals("흑백 필터", FilterPreset.ALL.indexOf(FilterPreset.MONO), specOf(a).filterIndex)
        assertTrue(specOf(a).summary().contains("흑백"))
    }

    @Test
    fun textEntryAddsStamp() {
        val a = openEditor()
        findText(a.window.decorView, "글자")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        val input = findEditText(a.window.decorView)
        assertNotNull("글자 입력칸", input)
        input!!.setText("우리 가족")
        findText(a.window.decorView, "넣기")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(1, specOf(a).texts.size)
        assertEquals("우리 가족", specOf(a).texts[0].text)
        assertFalse(specOf(a).isIdentity)
    }

    @Test
    fun mosaicPanelShowsGuide() {
        val a = openEditor()
        findText(a.window.decorView, "모자이크")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue(
            "모자이크 안내: ${texts(a.window.decorView)}",
            texts(a.window.decorView).any { it.contains("가릴 곳") }
        )
        assertEquals(View.VISIBLE, findText(a.window.decorView, "적용")?.visibility ?: View.GONE)
    }

    @Test
    fun largeFontKeepsNewToolsReadable() {
        val app = RuntimeEnvironment.getApplication()
        val cfg = android.content.res.Configuration(app.resources.configuration)
        cfg.fontScale = 2f
        app.resources.updateConfiguration(cfg, app.resources.displayMetrics)
        try {
            val a = openEditor()
            for (label in listOf("필터", "글자", "그리기", "모자이크")) {
                val v = findText(a.window.decorView, label)
                assertNotNull("$label 도구", v)
                val fm = v!!.paint.fontMetricsInt
                assertTrue("$label 줄 높이", v.height >= (fm.descent - fm.ascent))
            }
        } finally {
            cfg.fontScale = 1f
            app.resources.updateConfiguration(cfg, app.resources.displayMetrics)
        }
    }

    private fun findEditText(root: View): android.widget.EditText? {
        if (root is android.widget.EditText) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findEditText(root.getChildAt(i))?.let { return it }
        return null
    }
}
