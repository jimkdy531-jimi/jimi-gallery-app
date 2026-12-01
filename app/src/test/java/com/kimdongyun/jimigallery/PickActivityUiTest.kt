package com.kimdongyun.jimigallery

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.kimdongyun.jimigallery.core.MediaKind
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * v2.2.3 — **다른 앱에서 사진을 고를 때 지미 갤러리가 선택지에 뜨고, 고른 사진을 돌려주는지** 검증.
 *
 * 사용자 요청(2026-12-01 약속): "지미 갤러리를 기본 갤러리로 쓰고 싶다. 피클 같은 앱에서
 * 사진을 첨부할 때 지미 갤러리가 선택 목록에 뜨면 좋겠다."
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PickActivityUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
    }

    private fun photo(id: Long, video: Boolean = false): PhotoInfo = PhotoInfo(
        id = id,
        uriString = if (video) "content://media/external/video/media/$id"
        else "content://media/external/images/media/$id",
        name = if (video) "VID_$id.mp4" else "IMG_$id.jpg",
        mime = if (video) "video/mp4" else "image/jpeg",
        takenAt = 1_700_000_000_000L - id * 1000L,
        modifiedAt = 1_700_000_000_000L - id * 1000L,
        size = 4_096L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = if (video) "DCIM/카메라/" else "DCIM/카메라/",
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        durationMs = if (video) 3_000L else 0L
    )

    private fun build(intent: Intent): PickActivity {
        val a = Robolectric.buildActivity(PickActivity::class.java, intent).setup().get()
        // onCreate 가 실제 사진 목록을 읽는 스레드를 띄운다 — 끝날 때까지 잠깐 기다린다.
        Thread.sleep(120)
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        return a
    }

    /** 사진 목록과 그리드를 화면에 넣는다(기기 MediaStore 대신). */
    private fun inject(a: PickActivity, photos: List<PhotoInfo>) {
        val f = PickActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(a, photos)
        val m = PickActivity::class.java.getDeclaredMethod("showGrid")
        m.isAccessible = true
        m.invoke(a)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
    }

    private fun onPick(a: PickActivity, p: PhotoInfo) {
        val m = PickActivity::class.java.getDeclaredMethod("onPick", PhotoInfo::class.java)
        m.isAccessible = true
        m.invoke(a, p)
    }

    private fun returnSelected(a: PickActivity) {
        val m = PickActivity::class.java.getDeclaredMethod("returnSelected")
        m.isAccessible = true
        m.invoke(a)
    }

    private fun accepted(a: PickActivity, p: PhotoInfo): Boolean {
        val m = PickActivity::class.java.getDeclaredMethod("accepted", PhotoInfo::class.java)
        m.isAccessible = true
        return m.invoke(a, p) as Boolean
    }

    private fun selected(a: PickActivity): Int {
        val f = PickActivity::class.java.getDeclaredField("adapter")
        f.isAccessible = true
        val ad = f.get(a) as GalleryListAdapter?
        return ad?.selected?.size ?: 0
    }

    private fun pickIntent(multiple: Boolean): Intent =
        Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    // ---------------------------------------------------------------- 선택지에 뜨는가
    @Test
    fun `다른 앱의 사진 고르기 목록에 지미 갤러리가 뜬다`() {
        val pm = RuntimeEnvironment.getApplication().packageManager
        for (type in listOf("image/*", "video/*")) {
            for (action in listOf(Intent.ACTION_GET_CONTENT, Intent.ACTION_PICK)) {
                val intent = Intent(action).apply {
                    this.type = type
                    addCategory(Intent.CATEGORY_DEFAULT)
                }
                val names = pm.queryIntentActivities(intent, 0).map { it.activityInfo.name }
                assertTrue(
                    "$action $type 목록에 PickActivity 가 있어야 합니다 (실제: $names)",
                    names.contains(PickActivity::class.java.name)
                )
            }
        }
    }

    @Test
    fun `사진 첨부를 요청한 앱에는 이미지 형식을 돌려준다`() {
        val a = build(pickIntent(multiple = false))
        val p = photo(31L)
        onPick(a, p)

        val shadow = shadowOf(a)
        assertEquals(Activity.RESULT_OK, shadow.resultCode)
        assertNotNull("고른 사진 주소가 있어야 합니다", shadow.resultIntent)
        assertEquals(Uri.parse(p.uriString), shadow.resultIntent.data)
        assertTrue("받는 앱이 읽을 수 있게 권한을 실어 보낸다", shadow.resultIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("한 장 고르면 바로 닫힌다", Activity.RESULT_OK, shadow.resultCode)
        assertTrue(a.isFinishing)
    }

    @Test
    fun `여러 장 고르기를 지원하면 ClipData 로 모두 보낸다`() {
        val a = build(pickIntent(multiple = true))
        inject(a, (1L..5L).map { photo(it) })
        onPick(a, photo(2L))
        onPick(a, photo(4L))
        assertEquals(2, selected(a))
        returnSelected(a)

        val intent = shadowOf(a).resultIntent
        assertNotNull(intent)
        val clip = intent.clipData
        assertNotNull("여러 장은 ClipData 로 보낸다", clip)
        assertEquals(2, clip!!.itemCount)
        assertEquals(Uri.parse(photo(2L).uriString), clip.getItemAt(0).uri)
        assertEquals(Uri.parse(photo(4L).uriString), clip.getItemAt(1).uri)
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
    }

    @Test
    fun `다시 누르면 선택이 풀리고 고른 것이 없으면 보내지 않는다`() {
        val a = build(pickIntent(multiple = true))
        inject(a, (1L..5L).map { photo(it) })
        onPick(a, photo(3L))
        assertEquals(1, selected(a))
        onPick(a, photo(3L))
        assertEquals(0, selected(a))

        returnSelected(a)
        assertEquals("고른 사진이 없으면 결과 없이 그대로 둔다", Activity.RESULT_CANCELED, shadowOf(a).resultCode)
    }

    @Test
    fun `동영상만 요청하면 사진은 보여 주지 않는다`() {
        val a = build(
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "video/*"
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        assertTrue(accepted(a, photo(1L, video = true)))
        assertFalse(accepted(a, photo(2L, video = false)))
    }

    @Test
    fun `형식 목록을 주면 그 형식만`() {
        val a = build(
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "image/jpeg"))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        assertTrue("형식이 맞는 사진은 받는다", accepted(a, photo(1L)))
        assertFalse("목록에 없는 동영상은 안 받는다", accepted(a, photo(1L, video = true)))
    }

    @Test
    fun `취소하면 결과 없이 닫힌다`() {
        val a = build(pickIntent(multiple = false))
        val m = PickActivity::class.java.getDeclaredMethod("cancelPick")
        m.isAccessible = true
        m.invoke(a)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
    }
}
