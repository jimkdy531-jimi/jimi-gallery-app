package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

/** 썸네일 실패 이유 수집·표기(폴백 단계별 기록)를 검증한다. */
class ThumbAttemptTest {

    private val photo = PhotoInfo(
        id = 31,
        uriString = "content://media/external/images/media/31",
        name = "IMG_0031.heic",
        mime = "image/heic",
        takenAt = 0L,
        modifiedAt = 0L,
        size = 3_000_000L,
        width = 4080,
        height = 3072,
        bucket = "Camera",
        relPath = "DCIM/Camera/"
    )

    @Test
    fun recordsEachFallbackStageInOrder() {
        val a = ThumbAttempt(photo)
        a.record("사진 열기 실패", FileNotFoundException("No entry"))
        a.record("ImageDecoder", IOException("unsupported format"))
        a.record("BitmapFactory 가 크기를 읽지 못함(형식 미지원 가능: image/heic)")

        assertEquals(3, a.count)
        val reasons = a.reasons()
        assertTrue(reasons[0], reasons[0].startsWith("사진 열기 실패 FileNotFoundException: "))
        assertTrue(reasons[1], reasons[1].startsWith("ImageDecoder IOException: "))
        assertTrue(reasons[2], reasons[2].contains("image/heic"))

        val failure = a.failure()
        assertEquals("IMG_0031.heic", failure.photoName)
        assertEquals("image/heic", failure.mime)
        assertTrue("모든 단계가 한 줄에 남아야 합니다: ${failure.line}", failure.reason.contains(" / "))
        assertTrue(failure.line.startsWith("\"IMG_0031.heic\"(image/heic) "))
    }

    @Test
    fun emptyAttemptStillExplainsFailure() {
        val a = ThumbAttempt(photo)
        assertTrue(a.isEmpty)
        assertEquals("썸네일을 만들지 못했습니다", a.summary())
        assertTrue(a.failure().line.contains("IMG_0031.heic"))
    }

    @Test
    fun blankReasonIsIgnored() {
        val a = ThumbAttempt(photo)
        a.record("   ")
        assertTrue(a.isEmpty)
    }
}
