package com.kimdongyun.jimigallery

import android.Manifest
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.provider.MediaStore
import com.kimdongyun.jimigallery.core.DateFix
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
 * v2.2.6 — 사용자 제보 2·3의 앱 쪽 장치.
 *
 * ② 편집해 저장한 사진의 원래 날짜를 앱이 기억한다(AppPrefs).
 * ③ 앱을 켜 둔 채 찍은 사진·스크린샷을 스스로 알아채 목록을 다시 읽는다(ContentObserver).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MediaWatchV226UiTest {

    private val old = 1_468_000_000_000L
    private val now = 1_798_000_000_000L

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("jimi_gallery", Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
    }

    private fun imagesUri(): Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private fun videosUri(): Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private fun getBool(a: MainActivity, name: String): Boolean {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.getBoolean(a)
    }

    private fun observerOn(a: MainActivity, uri: Uri): ContentObserver? =
        shadowOf(a.contentResolver).getContentObservers(uri).firstOrNull()

    /** onCreate 가 띄운 목록 읽기 스레드가 끝날 때까지 잠깐 기다린다. */
    private fun awaitRefreshIdle(a: MainActivity) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS)
            if (!getBool(a, "refreshInFlight")) return
            Thread.sleep(20)
        }
    }

    // ------------------------------------------------------------ ② 사진 날짜 기억
    @Test
    fun `편집한 사진의 원래 날짜를 앱이 기억한다`() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = AppPrefs(app)

        prefs.setDateFix(7L, old, addedSec = 1_700_000_000L)

        val fixes: Map<Long, DateFix> = prefs.dateFixes()
        assertEquals(old, fixes[7L]!!.anchorMs)
        assertEquals(1_700_000_000L, fixes[7L]!!.addedSec)
        assertTrue("적은 시각을 남긴다", fixes[7L]!!.savedAtMs > 0L)
    }

    @Test
    fun `사라진 사진의 기억은 정리한다`() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = AppPrefs(app)
        prefs.setDateFix(7L, old)
        prefs.setDateFix(8L, old)

        prefs.pruneDateFixes(setOf(7L))

        assertTrue("목록에 있는 사진은 남긴다", prefs.dateFixes().containsKey(7L))
        assertTrue("방금 적은 기억은 30일 동안 남긴다", prefs.dateFixes().containsKey(8L))
    }

    // ------------------------------------------------------------ ③ 목록 스스로 새로 고침
    @Test
    fun `사진 목록을 지켜보는 감시자를 단다`() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertNotNull("사진 목록 감시자", observerOn(a, imagesUri()))
        assertNotNull("동영상 목록 감시자", observerOn(a, videosUri()))
    }

    @Test
    fun `사진이 생기면 잠시 뒤 한 번만 다시 읽는다`() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val obs = observerOn(a, imagesUri())!!

        obs.onChange(false, imagesUri())
        assertTrue("디바운스 예약", getBool(a, "mediaRefreshQueued"))

        // 여러 번 와도 예약은 하나(곧바로 다시 읽지 않는다).
        obs.onChange(false, imagesUri())
        obs.onChange(false, imagesUri())
        assertTrue(getBool(a, "mediaRefreshQueued"))

        ShadowLooper.idleMainLooper(MainActivity.MEDIA_REFRESH_DELAY_MS + 100L, TimeUnit.MILLISECONDS)
        assertFalse("한 번 읽고 나면 예약이 풀린다", getBool(a, "mediaRefreshQueued"))
    }

    @Test
    fun `화면이 꺼져 있으면 미뤄 두었다가 다시 켜질 때 읽는다`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        awaitRefreshIdle(a)
        injectPhotos(a)
        val obs = observerOn(a, imagesUri())!!

        controller.pause().stop()
        obs.onChange(false, imagesUri())
        assertTrue("미뤄 둔다", getBool(a, "mediaChangePending"))
        assertFalse("꺼져 있는 동안에는 읽지 않는다", getBool(a, "mediaRefreshQueued"))

        controller.start()
        assertTrue("다시 켜지면 예약한다", getBool(a, "mediaRefreshQueued"))
        controller.resume()
    }

    /** 목록이 비어 있으면 onResume 이 곧바로 다시 읽어 버리므로, 사진이 있는 상태로 만든다. */
    private fun injectPhotos(a: MainActivity) {
        val p = com.kimdongyun.jimigallery.core.PhotoInfo(
            id = 1L,
            uriString = "content://media/external/images/media/1",
            name = "IMG_1.jpg",
            mime = "image/jpeg",
            takenAt = 1_700_000_000_000L,
            modifiedAt = 1_700_000_000_000L,
            size = 1_000L,
            width = 100,
            height = 100,
            bucket = "카메라",
            relPath = "DCIM/카메라/"
        )
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(a, listOf(p))
    }

    @Test
    fun `화면을 닫으면 감시자를 뗀다`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        assertNotNull(observerOn(a, imagesUri()))

        controller.pause().stop().destroy()

        assertEquals(
            "닫은 뒤에는 감시자가 없다",
            0,
            shadowOf(a.contentResolver).getContentObservers(imagesUri()).size
        )
    }
}
