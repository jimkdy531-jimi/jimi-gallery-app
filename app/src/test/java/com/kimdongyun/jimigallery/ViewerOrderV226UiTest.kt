package com.kimdongyun.jimigallery

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import com.kimdongyun.jimigallery.core.PhotoInfo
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
import java.util.concurrent.TimeUnit

/**
 * v2.2.6 — 사용자 제보 1("사진을 클릭 후 다음이나 이전 사진으로 넘길 때 순차적으로 넘어가지 않음").
 *
 * 그리드는 화면에 보이는 순서를 그대로 넘기는데, v2.2.5 의 뷰어는 사진 목록을 다시 읽어
 * 시간 내림차순으로 늘어놓고 그 안에서 골라 썼다. 그래서 이름순·크기순 정렬, 날짜 묶음 화면,
 * 중복·정리 결과 화면에서는 엽 사진이 아니라 다른 사진이 나왔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ViewerOrderV226UiTest {

    private lateinit var imageFile: File

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        imageFile = File(app.cacheDir, "viewer-order.jpg").apply {
            writeBytes(ByteArray(64) { it.toByte() })
        }
    }

    private fun photo(id: Long, name: String = "IMG_$id.jpg", time: Long = 1_700_000_000_000L - id * 1_000L) = PhotoInfo(
        id = id,
        uriString = Uri.fromFile(imageFile).toString(),
        name = name,
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 1_000L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/"
    )

    /** 뷰어를 화면 순서 [order] 대로 연다(실제 기기에서는 MediaStore 에서 읽어 온다). */
    private fun open(order: List<PhotoInfo>, index: Int): PhotoActivity {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", order.getOrNull(index)?.id ?: -1L)
            .putExtra("photo_ids", order.map { it.id }.toLongArray())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()
        setField(a, "list", order)
        setField(a, "index", index)
        a.javaClass.getDeclaredMethod("applyViewer", Boolean::class.javaPrimitiveType).apply {
            isAccessible = true
            invoke(a, true)
        }
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        return a
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val f = target.javaClass.getDeclaredField(name)
        f.isAccessible = true
        f.set(target, value)
    }

    private fun pagerOf(a: PhotoActivity): ViewPager2 {
        val found = findPager(a.window.decorView)
        assertNotNull("사진을 넘길 페이저", found)
        return found!!
    }

    private fun findPager(root: View): ViewPager2? {
        if (root is ViewPager2) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findPager(root.getChildAt(i))?.let { return it }
        }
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

    @Test
    fun `넘겨받은 화면 순서로 뷰어 목록을 만든다`() {
        val one = photo(1L)
        val two = photo(2L)
        val three = photo(3L)
        // 갤러리 목록은 시간순(3 → 2 → 1)이지만, 화면은 이름순으로 2 → 1 → 3 이라고 하자.
        val arranged = PhotoActivity.arrangeViewer(listOf(three, two, one), listOf(2L, 1L, 3L))
        assertEquals(listOf(2L, 1L, 3L), arranged.map { it.id })
    }

    @Test
    fun `목록에 없는 사진(휴지통)은 뒤에서 채우고 순서는 지킨다`() {
        val a = photo(1L)
        val b = photo(2L)
        val trashed = photo(9L)
        val arranged = PhotoActivity.arrangeViewer(
            listOf(a, b), listOf(9L, 2L, 1L), extra = listOf(trashed)
        )
        assertEquals(listOf(9L, 2L, 1L), arranged.map { it.id })
    }

    @Test
    fun `넘겨받은 순서대로 옆 사진이 넘어간다`() {
        // 화면 순서: 둘째 → 첫째 → 셋째 (시간순은 첫째 → 둘째 → 셋째)
        val first = photo(1L, "첫째.jpg", time = 1_700_000_300_000L)
        val second = photo(2L, "둘째.jpg", time = 1_700_000_200_000L)
        val third = photo(3L, "셋째.jpg", time = 1_700_000_100_000L)
        val order = listOf(second, first, third)

        val a = open(order, index = 1) // 첫째를 연다
        assertEquals("장수 안내: ${texts(a.window.decorView)}", true,
            texts(a.window.decorView).any { it.startsWith("2 / 3") })

        a.javaClass.getDeclaredMethod("goTo", Int::class.javaPrimitiveType).apply {
            isAccessible = true
            invoke(a, 2)
        }
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)

        val shown = texts(a.window.decorView)
        assertTrue("화면에서 옆에 있던 셋째가 나와야 한다: $shown", shown.contains("셋째.jpg"))
        assertEquals(2, pagerOf(a).currentItem)
    }

    @Test
    fun `이전 사진도 화면 순서를 따른다`() {
        val first = photo(1L, "첫째.jpg", time = 1_700_000_300_000L)
        val second = photo(2L, "둘째.jpg", time = 1_700_000_200_000L)
        val third = photo(3L, "셋째.jpg", time = 1_700_000_100_000L)
        val order = listOf(second, first, third)

        val a = open(order, index = 1) // 첫째
        a.javaClass.getDeclaredMethod("goTo", Int::class.javaPrimitiveType).apply {
            isAccessible = true
            invoke(a, 0)
        }
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)

        assertTrue(
            "화면에서 앞에 있던 둘째가 나와야 한다: ${texts(a.window.decorView)}",
            texts(a.window.decorView).contains("둘째.jpg")
        )
    }
}
