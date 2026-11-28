package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.2 회귀 방지: 서버에 한 장도 안 올라갔는데 "100% 완료(지미 분류 대기)"로 보이던 버그.
 * 0장이면 반드시 실패로 판정하고, 원인(사진 이름·MIME·예외)을 문구에 남긴다.
 */
class UploadGuardTest {

    private fun fail(name: String = "IMG_0001.heic", mime: String = "image/heic", reason: String =
        "ImageDecoder: DecodeException: unsupported") = ThumbFailure(name, mime, reason)

    @Test
    fun zeroUploadedIsAlwaysFailureWithCause() {
        val f = fail()
        val v = UploadGuard.verdict(total = 120, uploaded = 0, failures = listOf(f))
        assertFalse("0장 업로드는 절대 완료가 되면 안 됩니다", v.complete)
        assertEquals(0, v.uploaded)
        assertTrue(
            "요구 문구(총 N장 중 0장 성공 + 원인)가 필요합니다: ${v.error}",
            v.error!!.startsWith("사진을 1장도 올리지 못했습니다 (총 120장 중 0장 성공). 원인: ")
        )
        assertTrue("첫 실패 사진 이름이 들어가야 합니다: ${v.error}", v.error!!.contains("IMG_0001.heic"))
        assertTrue("MIME 이 들어가야 합니다: ${v.error}", v.error!!.contains("image/heic"))
        assertTrue("예외 클래스가 들어가야 합니다: ${v.error}", v.error!!.contains("DecodeException"))
    }

    @Test
    fun zeroUploadedWithManyFailuresKeepsFirstReasonAndCount() {
        val failures = (1..5).map { fail("IMG_000$it.jpg", "image/jpeg", "권한 없음 SecurityException") }
        val v = UploadGuard.verdict(total = 5, uploaded = 0, failures = failures)
        assertFalse(v.complete)
        assertEquals(5, v.failed)
        assertTrue("실패 사유를 여러 장 요약해야 합니다: ${v.error}", v.error!!.contains("외 2장"))
    }

    @Test
    fun zeroUploadedWithoutAnyRecordedFailureStillExplains() {
        val v = UploadGuard.verdict(total = 30, uploaded = 0, failures = emptyList())
        assertFalse(v.complete)
        assertTrue(
            "이유를 못 남겼더라도 0장 실패로 처리해야 합니다: ${v.error}",
            v.error!!.contains("썸네일을 만들지 못했습니다")
        )
        assertEquals(30, v.failed)
    }

    @Test
    fun zeroUploadedCarriesAccessHint() {
        val v = UploadGuard.verdict(
            total = 10,
            uploaded = 0,
            failures = listOf(fail()),
            notes = listOf("사진 접근이 '일부 사진만 허용' 상태입니다")
        )
        assertFalse(v.complete)
        assertTrue("권한 안내를 덧붙여야 합니다: ${v.error}", v.error!!.contains("일부 사진만 허용"))
    }

    @Test
    fun partialUploadCompletesWithSkippedCountAndSummary() {
        val failures = (1..5).map { fail("BROKEN_$it.avif", "image/avif", "BitmapFactory 변환 실패(형식 미지원 가능)") }
        val v = UploadGuard.verdict(total = 120, uploaded = 115, failures = failures)
        assertTrue("일부만 실패해도 성공분이 있으면 진행합니다", v.complete)
        assertEquals(115, v.uploaded)
        assertEquals(5, v.failed)
        assertTrue("요약 문구가 필요합니다: ${v.error}", v.error!!.startsWith("120장 중 115장 전송, 5장 건너뜀: "))
        assertTrue(v.error!!.contains("BROKEN_1.avif"))
    }

    @Test
    fun partialUploadUsesRealFailedCountBeyondStoredReasons() {
        val kept = (1..20).map { fail("IMG_$it.jpg", "image/jpeg", "메모리 부족") }
        val v = UploadGuard.verdict(total = 120, uploaded = 95, failures = kept, failedCount = 25)
        assertTrue(v.complete)
        assertEquals(25, v.failed)
        assertTrue("보관한 사유가 20개여도 실제 25장으로 셉니다: ${v.error}", v.error!!.contains("25장 건너뜀"))
    }

    @Test
    fun cleanUploadHasNoError() {
        val v = UploadGuard.verdict(total = 120, uploaded = 120, failures = emptyList())
        assertTrue(v.complete)
        assertEquals(0, v.failed)
        assertNull(v.error)
    }

    @Test
    fun serverShortfallIsNotedWithoutClaimingZero() {
        val v = UploadGuard.verdict(
            total = 8,
            uploaded = 6,
            failures = emptyList(),
            notes = listOf("서버 저장 6/8장")
        )
        assertTrue(v.complete)
        assertTrue("서버 저장 수 부족을 알려야 합니다: ${v.error}", v.error!!.contains("서버 저장 6/8장"))
    }

    @Test
    fun nothingToSend() {
        val v = UploadGuard.verdict(total = 0, uploaded = 0, failures = emptyList())
        assertFalse(v.complete)
        assertEquals("보낼 사진이 없습니다.", v.error)
    }
}
