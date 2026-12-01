package com.kimdongyun.jimigallery

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import com.kimdongyun.jimigallery.core.MediaKind
import com.kimdongyun.jimigallery.core.PhotoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
import java.util.concurrent.TimeUnit

/**
 * v2.2.3 — **스크롤 자리 복원** 회귀 검증.
 *
 * 사용자 제보: "사진을 스와이프해서 내려서 보다가 뒤로 가기를 누르면
 * 스크롤했던 자리로 돌아오지 않고 다시 처음으로 돌아간다."
 *
 * 1. 목록을 다시 그려도(즐겨찾기·편집·삭제 뒤 새로 고침) 보던 줄로 돌아온다.
 * 2. 뷰어에서 좌우로 넘겨 다른 사진을 보고 닫으면 그 사진 자리로 따라간다.
 * 3. 뷰어는 마지막으로 본 사진 id 를 결과에 실어 보낸다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScrollRestoreUiTest {

    private companion object {
        /** MainActivity.REQ_PHOTO — 뷰어 요청 코드. */
        const val REQ_PHOTO = 104
    }

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun content(a: MainActivity): View = a.findViewById(R.id.content)

    private fun photo(id: Long, time: Long): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = "IMG_$id.jpg",
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 2_048L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/",
        kind = MediaKind.IMAGE
    )

    private fun inject(a: MainActivity, photos: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(a, photos)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(a)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
    }

    private fun call(a: MainActivity, name: String) {
        val m = MainActivity::class.java.getDeclaredMethod(name)
        m.isAccessible = true
        m.invoke(a)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
    }

    private fun setLong(a: MainActivity, name: String, value: Long) {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        f.setLong(a, value)
    }

    private fun getLong(a: MainActivity, name: String): Long {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.getLong(a)
    }

    private fun deliverResult(a: MainActivity, requestCode: Int, resultCode: Int, data: Intent?) {
        val m = MainActivity::class.java.getDeclaredMethod(
            "onActivityResult",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Intent::class.java
        )
        m.isAccessible = true
        m.invoke(a, requestCode, resultCode, data)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
    }

    private fun firstGrid(root: View): PinchGridView? {
        if (root is PinchGridView) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) firstGrid(root.getChildAt(i))?.let { return it }
        return null
    }

    /** 이 사진이 들어 있는 줄(사진 줄이면 그 줄, 아니면 -1). */
    private fun rowOf(ad: GalleryListAdapter, id: Long): Int {
        ad.rows.forEachIndexed { i, r ->
            if (r is GalleryListAdapter.Row.PhotoRow && r.photos.any { it.id == id }) return i
        }
        return -1
    }

    private fun list(): List<PhotoInfo> =
        (1..90L).map { photo(it, 1_700_000_000_000L - it * 60_000L) }

    @Test
    fun `목록을 다시 그려도 보던 자리로 돌아온다`() {
        val a = open()
        inject(a, list())
        val grid = firstGrid(content(a))
        assertNotNull("사진 그리드가 있어야 합니다", grid)
        grid!!.setSelectionFromTop(10, 0)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        assertEquals(10, grid.firstVisiblePosition)

        // 뷰어를 열기 직전 MainActivity 가 하는 일과 같다.
        call(a, "rememberGridScroll")
        // 즐겨찾기·편집·삭제 뒤처럼 목록을 통째로 다시 그린다.
        call(a, "rebuildScreen")

        val again = firstGrid(content(a))
        assertNotNull(again)
        assertNotSame("새 그리드로 다시 그려져야 합니다", grid, again)
        assertEquals("보던 줄로 돌아와야 합니다", 10, again!!.firstVisiblePosition)
    }

    @Test
    fun `사진이 몇 장 늘어나도 보던 사진 자리를 따라간다`() {
        val a = open()
        val before = list()
        inject(a, before)
        val grid = firstGrid(content(a))!!
        grid.setSelectionFromTop(10, 0)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        call(a, "rememberGridScroll")

        // 편집 사본처럼 목록 맨 앞에 새 사진이 들어온 경우 — 줄이 하나 밀려도 같은 사진을 보여 준다.
        val ad = grid.adapter as GalleryListAdapter
        val anchorRow = 10
        val anchorPhoto = (ad.rows[anchorRow] as GalleryListAdapter.Row.PhotoRow).photos.first()
        val grown = listOf(photo(999L, 1_700_000_100_000L)) + before
        inject(a, grown)

        val again = firstGrid(content(a))!!
        val newAd = again.adapter as GalleryListAdapter
        val newRow = rowOf(newAd, anchorPhoto.id)
        assertTrue("기억한 사진이 새 목록에도 있어야 합니다", newRow > 0)
        assertEquals("같은 사진이 맨 위에 와야 합니다", newRow, again.firstVisiblePosition)
    }

    @Test
    fun `뷰어에서 넘겨 본 사진 자리로 따라간다`() {
        val a = open()
        val photos = list()
        inject(a, photos)
        val grid = firstGrid(content(a))!!
        val ad = grid.adapter as GalleryListAdapter
        assertEquals(0, grid.firstVisiblePosition)

        // 1번 사진을 열었다가, 뷰어에서 좌우로 넘겨 60번 사진을 보고 닫았다(바꾼 것은 없음).
        setLong(a, "lastOpenedPhotoId", photos[0].id)
        deliverResult(
            a, REQ_PHOTO, Activity.RESULT_CANCELED,
            Intent().putExtra(PhotoActivity.EXTRA_LAST_ID, photos[60].id)
        )

        val target = rowOf(ad, photos[60].id)
        assertTrue("60번 사진이 목록에 있어야 합니다", target > 0)
        assertEquals(
            "넘겨 본 사진이 맨 위에 와야 합니다",
            target, firstGrid(content(a))!!.firstVisiblePosition
        )
    }

    @Test
    fun `같은 사진을 보고 닫으면 화면을 건드리지 않는다`() {
        val a = open()
        val photos = list()
        inject(a, photos)
        val grid = firstGrid(content(a))!!
        grid.setSelectionFromTop(12, 0)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        call(a, "rememberGridScroll")

        setLong(a, "lastOpenedPhotoId", photos[0].id)
        deliverResult(
            a, REQ_PHOTO, Activity.RESULT_CANCELED,
            Intent().putExtra(PhotoActivity.EXTRA_LAST_ID, photos[0].id)
        )

        // 그리드를 새로 만들지 않고, 보던 줄 그대로.
        assertTrue("그리드가 그대로여야 합니다", grid === firstGrid(content(a)))
        assertEquals(12, grid.firstVisiblePosition)
    }

    @Test
    fun `뷰어는 마지막으로 본 사진 id 를 결과에 싣는다`() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 7L)
            .putExtra("photo_ids", longArrayOf(7L, 8L, 9L))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()

        val f = PhotoActivity::class.java.getDeclaredField("list")
        f.isAccessible = true
        f.set(activity, (7L..9L).map { photo(it, 1_700_000_000_000L) })
        val i = PhotoActivity::class.java.getDeclaredField("index")
        i.isAccessible = true
        i.setInt(activity, 1)

        val finish = PhotoActivity::class.java.getDeclaredMethod("finishWithResult")
        finish.isAccessible = true
        finish.invoke(activity)

        val result = org.robolectric.Shadows.shadowOf(activity)
        assertEquals(Activity.RESULT_CANCELED, result.resultCode)
        assertEquals(8L, result.resultIntent.getLongExtra(PhotoActivity.EXTRA_LAST_ID, -1L))
    }
}
