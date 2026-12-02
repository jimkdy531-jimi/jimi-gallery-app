package com.kimdongyun.jimigallery

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import com.kimdongyun.jimigallery.core.PhotoInfo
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
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v2.2.5 — 사진 크게 보기를 `ViewPager2` 로 바꾼 뒤의 약속.
 *
 * 사용자 제보(v2.2.4 실기기): "사진 클릭해서 옆으로 넘길 때, 좀 더 부드럽게 넘어갔으면 좋겠어.
 * 깜빡이는 게 불편하네."
 * 원인은 한 화면(`ZoomImageView` 하나)에 비트맵을 갈아 끼우던 방식이었다. 이제 사진마다
 * 자기 페이지가 있고, 앞뒤 한 장을 미리 만들어 두어 손가락을 대고 밀면 그 사진이 따라온다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ViewerPagerV225UiTest {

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
        imageFile = File(app.cacheDir, "pager-source.jpg").apply {
            writeBytes(ByteArray(64) { it.toByte() })
        }
    }

    private fun photo(id: Long, name: String = "IMG_$id.jpg", time: Long = 1_700_000_000_000L) = PhotoInfo(
        id = id,
        uriString = Uri.fromFile(imageFile).toString(),
        name = name,
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 1000L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/"
    )

    /** 사진 목록을 넣은 보기 화면 — 실제 기기에서는 MediaStore 에서 읽어 온다. */
    private fun open(photos: List<PhotoInfo>, index: Int): PhotoActivity {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", photos.getOrNull(index)?.id ?: -1L)
            .putExtra("photo_ids", photos.map { it.id }.toLongArray())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()
        setField(a, "list", photos)
        setField(a, "index", index)
        a.javaClass.getDeclaredMethod("applyViewer", Boolean::class.javaPrimitiveType).apply {
            isAccessible = true
            invoke(a, true)
        }
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        return a
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val f = target.javaClass.getDeclaredField(name)
        f.isAccessible = true
        f.set(target, value)
    }

    private fun getField(target: Any, name: String): Any? {
        val f = target.javaClass.getDeclaredField(name)
        f.isAccessible = true
        return f.get(target)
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
    fun `사진마다 자기 페이지를 가진 페이저로 넘긴다`() {
        val photos = listOf(photo(1L), photo(2L), photo(3L))
        val a = open(photos, index = 1)
        val pager = pagerOf(a)

        assertEquals("좌우로 넘긴다", ViewPager2.ORIENTATION_HORIZONTAL, pager.orientation)
        assertEquals("앞뒤 한 장을 미리 만들어 둔다", 1, pager.offscreenPageLimit)
        assertEquals("사진 수만큼 페이지", 3, pager.adapter?.itemCount)
        assertEquals("열었던 사진 자리에서 시작", 1, pager.currentItem)
        assertTrue(
            "장수 안내: ${texts(a.window.decorView)}",
            texts(a.window.decorView).any { it.startsWith("2 / 3") }
        )
    }

    @Test
    fun `옆 사진으로 넘기면 그 사진 정보로 바뀐다`() {
        val photos = listOf(photo(1L, "첫사진.jpg"), photo(2L, "둘째.jpg"), photo(3L, "셋째.jpg"))
        val a = open(photos, index = 0)
        val pager = pagerOf(a)

        a.javaClass.getDeclaredMethod("goTo", Int::class.javaPrimitiveType).apply {
            isAccessible = true
            invoke(a, 1)
        }
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)

        assertEquals("페이저가 둘째 사진으로", 1, pager.currentItem)
        val shown = texts(a.window.decorView)
        assertTrue("이름이 바뀐다: $shown", shown.contains("둘째.jpg"))
        assertTrue("장수가 바뀐다: $shown", shown.any { it.startsWith("2 / 3") })
    }

    @Test
    fun `마지막 사진에서 더 넘기면 안내만 하고 자리를 지킨다`() {
        val photos = listOf(photo(1L), photo(2L))
        val a = open(photos, index = 1)
        val pager = pagerOf(a)

        a.javaClass.getDeclaredMethod("goTo", Int::class.javaPrimitiveType).apply {
            isAccessible = true
            invoke(a, 2)
        }

        assertEquals("그 자리에 그대로", 1, pager.currentItem)
        assertEquals("마지막 사진입니다", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `확대하면 페이지 넘김을 잠그고 축소하면 다시 푼다`() {
        val photos = listOf(photo(1L), photo(2L))
        val a = open(photos, index = 0)
        val pager = pagerOf(a)
        val adapter = getField(a, "pageAdapter") as PhotoPagerAdapter

        adapter.onZoomChanged?.invoke(0, 2.5f)
        assertFalse("확대 상태에서는 옆으로 밀어도 넘어가지 않는다", pager.isUserInputEnabled)

        adapter.onZoomChanged?.invoke(0, 1f)
        assertTrue("원래 크기로 돌아오면 다시 넘길 수 있다", pager.isUserInputEnabled)
    }

    @Test
    fun `화면 채우기는 지금 페이지에 바로 적용된다`() {
        val photos = listOf(photo(1L), photo(2L))
        val a = open(photos, index = 0)
        val adapter = getField(a, "pageAdapter") as PhotoPagerAdapter

        a.javaClass.getDeclaredMethod("toggleFill").apply { isAccessible = true; invoke(a) }
        assertTrue("채우기 상태를 페이지에 알린다", adapter.fillMode)
        assertEquals("화면에 꽉 채웁니다", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `마지막으로 본 사진 id 를 결과에 싣는다`() {
        val photos = listOf(photo(7L), photo(8L), photo(9L))
        val a = open(photos, index = 2)

        a.javaClass.getDeclaredMethod("finishWithResult").apply { isAccessible = true; invoke(a) }

        val result = org.robolectric.Shadows.shadowOf(a)
        assertEquals(9L, result.resultIntent.getLongExtra(PhotoActivity.EXTRA_LAST_ID, -1L))
    }
}
