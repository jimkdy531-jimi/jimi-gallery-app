package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

/**
 * v2.2.5 — 편집본 저장의 핵심 순서: **앱 안 임시 파일에 EXIF 를 먼저 새기고 → 다시 읽어 확인하고 →
 * 그 바이트를 그대로 복사한다.**
 *
 * 사용자 제보(v2.2.4 실기기): "사진 수정했는데, 아직도 최신으로 올라가네."
 * 원인은 저장한 뒤 MediaStore FD 로 EXIF 를 새기던 순서였다(삼성 갤럭시에서 조용히 실패).
 * 그래서 바이트에 날짜를 먼저 박는 방식으로 뒤집었고, 이 테스트가 그 약속을 지킨다.
 *
 * EXIF 를 다루는 `androidx.exifinterface` 가 안드로이드 클래스를 쓰므로 Robolectric 에서 돈다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditSaveFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 EXIF 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    /** 실제 JPEG(1x1) — EXIF 를 새기려면 진짜 JPEG 구조여야 한다. */
    private fun jpeg(name: String = "photo.jpg"): File {
        val f = File(tmp.root, name)
        f.writeBytes(Base64.getDecoder().decode(TINY_JPEG))
        return f
    }

    @Test
    fun `임시 파일에 새긴 촬영일은 다시 읽어도 그대로다`() {
        val f = jpeg()
        val shot = 1_600_000_000_000L

        assertTrue("EXIF 새기기 성공", EditSaveFiles.writeDate(f, shot))
        assertEquals("파일에서 다시 읽은 촬영일", shot, EditSaveFiles.readDate(f))
        assertTrue("새긴 날짜가 원본과 같다", EditSaveFiles.keepsDate(f, shot))
    }

    @Test
    fun `날짜를 새긴 파일을 그대로 복사해도 촬영일이 살아 있다`() {
        // 실제 저장 순서: 임시 파일에 쓰기 → EXIF 새기기 → (확인) → MediaStore 로 바이트 복사.
        val shot = 1_610_000_000_000L
        val tmpFile = jpeg("edit_save_tmp.jpg")
        assertTrue(EditSaveFiles.writeDate(tmpFile, shot))
        assertEquals("새기기 직후 확인", shot, EditSaveFiles.readDate(tmpFile))

        val out = ByteArrayOutputStream()
        val copied = EditSaveFiles.copyBytes(tmpFile, out)
        assertEquals("바이트를 그대로 복사한다", tmpFile.length(), copied)

        val target = File(tmp.root, "copied.jpg")
        target.writeBytes(out.toByteArray())
        assertEquals("복사본에도 촬영일이 그대로", shot, EditSaveFiles.readDate(target))
        assertTrue(EditSaveFiles.keepsDate(target, shot))
    }

    @Test
    fun `EXIF 세 가지 날짜를 모두 새긴다`() {
        val f = jpeg()
        val shot = 1_500_000_000_000L
        assertTrue(EditSaveFiles.writeDate(f, shot))

        val exif = androidx.exifinterface.media.ExifInterface(f.absolutePath)
        val expected = EditDate.formatExif(shot)
        assertEquals(expected, exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals(expected, exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_DIGITIZED))
        assertEquals(expected, exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME))
    }

    @Test
    fun `새길 날짜가 없으면 아무것도 하지 않는다`() {
        val f = jpeg()
        val before = f.readBytes()

        assertFalse("0 은 새기지 않는다", EditSaveFiles.writeDate(f, 0L))
        assertEquals("파일을 건드리지 않는다", before.size, f.readBytes().size)
        assertEquals("촬영일 없음", 0L, EditSaveFiles.readDate(f))
    }

    @Test
    fun `JPEG 가 아닌 파일이어도 실패로 알리고 터지지 않는다`() {
        val f = File(tmp.root, "not-image.jpg").apply { writeBytes(ByteArray(64) { it.toByte() }) }
        assertFalse(EditSaveFiles.writeDate(f, 1_600_000_000_000L))
        assertFalse(EditSaveFiles.keepsDate(f, 1_600_000_000_000L))
        assertEquals(0L, EditSaveFiles.readDate(f))
    }

    @Test
    fun `없는 파일은 실패로 알린다`() {
        assertFalse(EditSaveFiles.writeDate(File(tmp.root, "없음.jpg"), 1_600_000_000_000L))
        assertFalse(EditSaveFiles.writeDate(null, 1_600_000_000_000L))
        assertEquals(0L, EditSaveFiles.readDate(File(tmp.root, "없음.jpg")))
    }

    companion object {
        /** 1x1 흰색 JPEG — EXIF(APP1)를 넣을 수 있는 최소한의 실제 이미지. */
        private const val TINY_JPEG =
            "/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwc" +
                "KDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAABAAEBAREA/8QAFAABAAAAAAAAAAAAAAAAAAAACf/EABQQAQAAAAAAAAAA" +
                "AAAAAAAAAAD/2gAIAQEAAD8AKp//2Q=="
    }
}
