package com.kimdongyun.jimigallery

import android.content.Intent
import android.net.Uri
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v2.2.3 — 편집 저장이 **원본 촬영일**을 지키는지 화면 쪽에서 확인.
 *
 * 사용자 제보: "편집을 하고 나면 저장했을 때 수정한 날짜로 원본이 바뀌는 것 같다."
 * 저장할 때 파일 EXIF 와 MediaStore(`DATE_TAKEN`·`DATE_MODIFIED`) 양쪽에 원본 날짜를 다시 적는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class EditDatePreserveUiTest {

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
        imageFile = File(app.cacheDir, "edit-date.jpg").apply {
            writeBytes(ByteArray(64) { it.toByte() })
        }
    }

    private fun open(taken: Long): PhotoEditorActivity {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoEditorActivity::class.java).apply {
            putExtra(PhotoEditorActivity.EXTRA_URI, Uri.fromFile(imageFile).toString())
            putExtra(PhotoEditorActivity.EXTRA_NAME, "IMG_2016.jpg")
            putExtra(PhotoEditorActivity.EXTRA_REL, "DCIM/카메라/")
            putExtra(PhotoEditorActivity.EXTRA_TAKEN, taken)
            putExtra(PhotoEditorActivity.EXTRA_ID, 77L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val a = Robolectric.buildActivity(PhotoEditorActivity::class.java, intent).setup().get()
        Thread.sleep(80)
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)
        return a
    }

    private fun longField(a: PhotoEditorActivity, name: String): Long {
        val f = PhotoEditorActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.getLong(a)
    }

    private fun longField(a: PhotoEditorActivity, name: String, value: Long) {
        val f = PhotoEditorActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        f.setLong(a, value)
    }

    @Test
    fun `편집 화면은 원본 촬영일을 읽어 둔다`() {
        val taken = 1_600_000_000_000L
        val a = open(taken)
        assertEquals("넘겨받은 촬영일을 지킨다", taken, longField(a, "shotAt"))
    }

    @Test
    fun `덮어쓰기는 원본 날짜를 MediaStore 에 되돌린다`() {
        val a = open(0L)
        val shot = 1_500_000_000_000L
        val modified = 1_610_000_000_000L
        longField(a, "shotAt", shot)
        longField(a, "originalModifiedAt", modified)

        val uri = Uri.parse("content://media/external/images/media/77")
        val m = PhotoEditorActivity::class.java.getDeclaredMethod("applyOriginalDates", Uri::class.java)
        m.isAccessible = true
        m.invoke(a, uri)

        val statements = shadowOf(a.contentResolver).updateStatements
        assertTrue("MediaStore 를 고쳐야 합니다", statements.isNotEmpty())
        val values = statements.last().contentValues
        assertNotNull(values)
        assertEquals("촬영일을 원본으로", shot, values.getAsLong(android.provider.MediaStore.Images.Media.DATE_TAKEN))
        assertEquals(
            "수정일도 원본으로(초 단위)",
            modified / 1000L,
            values.getAsLong(android.provider.MediaStore.Images.Media.DATE_MODIFIED)
        )
    }

    @Test
    fun `촬영일을 모르는 사진은 수정일만 지킨다`() {
        val a = open(0L)
        val modified = 1_610_000_000_000L
        longField(a, "shotAt", 0L)
        longField(a, "originalModifiedAt", modified)

        val m = PhotoEditorActivity::class.java.getDeclaredMethod("applyOriginalDates", Uri::class.java)
        m.isAccessible = true
        m.invoke(a, Uri.parse("content://media/external/images/media/78"))

        val values = shadowOf(a.contentResolver).updateStatements.last().contentValues
        assertTrue(
            "촬영일을 모르면 DATE_TAKEN 을 건드리지 않는다",
            !values.containsKey(android.provider.MediaStore.Images.Media.DATE_TAKEN)
        )
        assertEquals(modified / 1000L, values.getAsLong(android.provider.MediaStore.Images.Media.DATE_MODIFIED))
    }
}
