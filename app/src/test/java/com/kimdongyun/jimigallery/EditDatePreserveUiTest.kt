package com.kimdongyun.jimigallery

import android.content.Intent
import android.net.Uri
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
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v2.2.3 / v2.2.4 — 편집 저장이 **원본 날짜**를 지키는지 화면 쪽에서 확인.
 *
 * 사용자 제보(v2.2.3 실기기): "원본 덮어쓰기 하니까 가장 최신 파일로 다시 올라오네."
 * 원인: 안드로이드 11+ 의 사진 목록(MediaProvider)은 앱이 보낸 `DATE_TAKEN`·`DATE_MODIFIED` 갱신을
 * 받지 않으므로(파일을 다시 읽은 값이 진짜), 촬영일이 없던 사진은 파일을 새로 쓴 순간 '오늘'이 됐다.
 * v2.2.4 는 **파일 EXIF 에 원본 날짜를 새기고(촬영일이 없으면 원본 수정일을 승계) 파일 수정 시각을
 * 되돌린 뒤**, 목록에 정말 그 날짜로 남았는지 되읽어 확인한다.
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

    private fun objField(a: PhotoEditorActivity, name: String, value: Any?) {
        val f = PhotoEditorActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        f.set(a, value)
    }

    private fun applyOriginalDates(a: PhotoEditorActivity, u: Uri): Boolean {
        val m = PhotoEditorActivity::class.java.getDeclaredMethod("applyOriginalDates", Uri::class.java)
        m.isAccessible = true
        return m.invoke(a, u) as Boolean
    }

    @Test
    fun `편집 화면은 목록에 보이던 촬영일을 지킬 날짜로 잡는다`() {
        val taken = 1_600_000_000_000L
        val a = open(taken)
        assertEquals("넘겨받은 촬영일을 지킨다", taken, longField(a, "anchorAt"))
        assertEquals("촬영일이 있으면 촬영일 그대로", taken, longField(a, "shotAt"))
    }

    @Test
    fun `촬영일이 없던 사진은 원본 수정일을 촬영일로 승계한다`() {
        // 카톡으로 받은 사진처럼 DATE_TAKEN·EXIF 가 없는 사진. 목록에 보이던 날짜는 수정일이다.
        val modified = 1_610_000_000_000L
        val a = open(0L)
        assertEquals(0L, longField(a, "shotAt"))
        longField(a, "anchorAt", modified)
        longField(a, "originalModifiedAt", modified)

        applyOriginalDates(a, Uri.parse("content://media/external/images/media/78"))

        val values = shadowOf(a.contentResolver).updateStatements.last().contentValues
        assertNotNull(values)
        assertEquals(
            "촬영일이 없어도 원본 수정일을 DATE_TAKEN 으로 남긴다",
            modified,
            values!!.getAsLong(android.provider.MediaStore.Images.Media.DATE_TAKEN)
        )
        assertEquals(
            "수정일도 원본 값(초 단위)",
            modified / 1000L,
            values.getAsLong(android.provider.MediaStore.Images.Media.DATE_MODIFIED)
        )
    }

    @Test
    fun `덮어쓰기는 원본 날짜를 MediaStore 에 한 번 더 보낸다`() {
        val a = open(0L)
        val shot = 1_500_000_000_000L
        longField(a, "shotAt", shot)
        longField(a, "originalModifiedAt", shot)
        longField(a, "anchorAt", shot)

        applyOriginalDates(a, Uri.parse("content://media/external/images/media/77"))

        val statements = shadowOf(a.contentResolver).updateStatements
        assertTrue("MediaStore 를 고쳐야 합니다", statements.isNotEmpty())
        val values = statements.last().contentValues
        assertNotNull(values)
        assertEquals(shot, values!!.getAsLong(android.provider.MediaStore.Images.Media.DATE_TAKEN))
        assertEquals(
            shot / 1000L,
            values.getAsLong(android.provider.MediaStore.Images.Media.DATE_MODIFIED)
        )
    }

    @Test
    fun `목록이 날짜를 되돌려 주지 않으면 지키지 못했다고 알린다`() {
        // 가짜 MediaStore 는 값을 받아 주지 않으므로(되읽으면 0) 지켰다고 볼 수 없다.
        val a = open(0L)
        longField(a, "anchorAt", 1_500_000_000_000L)
        val kept = applyOriginalDates(a, Uri.parse("content://media/external/images/media/79"))
        assertFalse("확인되지 않으면 false", kept)
    }

    @Test
    fun `저장한 파일의 수정 시각을 원본으로 되돌린다`() {
        val original = 1_500_000_000_000L
        val a = open(0L)
        longField(a, "anchorAt", original)
        objField(a, "filePath", imageFile.absolutePath)

        applyOriginalDates(a, Uri.fromFile(imageFile))

        assertEquals(
            "파일 수정 시각이 원본으로 돌아간다",
            original,
            imageFile.lastModified()
        )
    }
}
