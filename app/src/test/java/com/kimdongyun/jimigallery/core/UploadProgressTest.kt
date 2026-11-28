package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 진행률·상태 문구가 사용자가 요청한 형태("35 / 120장 (29%)")로 나오는지 확인한다. */
class UploadProgressTest {

    @Test
    fun percentIsFloorAndClamped() {
        assertEquals(0, UploadProgress.percent(0, 120))
        assertEquals(20, UploadProgress.percent(24, 120))
        assertEquals(29, UploadProgress.percent(35, 120))
        assertEquals(100, UploadProgress.percent(120, 120))
        assertEquals(100, UploadProgress.percent(130, 120))
        assertEquals(0, UploadProgress.percent(5, 0))
        assertEquals(0, UploadProgress.percent(-3, 120))
    }

    @Test
    fun countPercentWording() {
        assertEquals("35 / 120장 (29%)", UploadProgress.countPercent(35, 120))
        assertEquals("0 / 0장 (0%)", UploadProgress.countPercent(0, 0))
    }

    @Test
    fun uploadAndCopyLabels() {
        assertEquals("24 / 120장 업로드 중 · 20%", UploadProgress.uploadLabel(24, 120))
        assertEquals("12 / 120장 복사 중 · 10%", UploadProgress.copyLabel(12, 120))
        assertEquals(
            "12 / 4683장 복사 중 · 0%",
            UploadProgress.copyLabel(12, 4683)
        )
    }

    @Test
    fun copyingLabelShowsCurrentFolder() {
        assertEquals(
            "12 / 4683장 복사 중 · 0% · 지금: 01 가족·생활 2016-2017",
            UploadProgress.copyingLabel(12, 4683, "01 가족·생활 2016-2017")
        )
        assertEquals(
            "12 / 4683장 복사 중 · 0%",
            UploadProgress.copyingLabel(12, 4683, "")
        )
        assertEquals("SD 카드로 복사 중 · 지금: 가족", UploadProgress.copyStateLine("가족"))
        assertTrue(UploadProgress.copyStateLine("").contains("폴더를 준비하는 중"))
    }

    @Test
    fun applySummaryCountsInSdMoveAndCopy() {
        val stats = UploadProgress.ApplyStats(
            total = 4683,
            movedInSd = 4600,
            copied = 20,
            alreadyThere = 60,
            failed = 3,
            cleaned = 2,
            toDelete = 4680
        )
        assertEquals(4680, stats.onSd)
        val text = UploadProgress.applySummary(stats)
        assertTrue(text, text.startsWith("SD 카드 복사 완료 · 4680장 SD 카드에 정리됨"))
        assertTrue(text, text.contains("바로 옮김 4600장"))
        assertTrue(text, text.contains("복사 20장"))
        assertTrue(text, text.contains("중복 사본 2개 정리"))
        assertTrue(text, text.contains("실패 3장"))
        assertTrue(text, text.contains("원본 4680장 정리 대기"))
    }

    @Test
    fun applySummaryWithoutLeftoversSaysNothingToDelete() {
        val text = UploadProgress.applySummary(
            UploadProgress.ApplyStats(total = 10, movedInSd = 10)
        )
        assertEquals("SD 카드 복사 완료 · 10장 SD 카드에 정리됨\n바로 옮김 10장", text)
    }

    @Test
    fun waitingLabelShowsCountAndLastCheckTime() {
        val ts = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 28, 14, 5, 12)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(
            "업로드 완료 · 지미가 분류표 작성 대기 중 (현재 120장 대기 중 · 마지막 확인 14:05:12)",
            UploadProgress.waitingLabel(120, ts)
        )
        assertEquals(
            "업로드 완료 · 지미가 분류표 작성 대기 중 (현재 120장 대기 중)",
            UploadProgress.waitingLabel(120, 0)
        )
    }

    @Test
    fun readyLabelShowsFolders() {
        assertEquals(
            "정리안 도착! (총 120장 → 7개 폴더 분류 완료)",
            UploadProgress.readyLabel(120, 7)
        )
    }

    @Test
    fun failedLabelKeepsCounts() {
        assertEquals("업로드 중단 · 24 / 120장 (20%)", UploadProgress.failedLabel(24, 120))
    }

    @Test
    fun statusNamesSurviveRoundTrip() {
        for (s in UploadStatus.entries) {
            assertEquals(s, UploadStatus.fromName(s.name))
        }
        assertEquals(UploadStatus.IDLE, UploadStatus.fromName(null))
        assertEquals(UploadStatus.IDLE, UploadStatus.fromName("모르는값"))
        assertEquals("업로드 중", UploadStatus.UPLOADING.label)
        assertEquals("복사 중", UploadStatus.APPLYING.label)
    }

    @Test
    fun resumeOnlyWhenPartiallyDone() {
        assertTrue(UploadProgress.canResume(UploadStatus.FAILED, 24, 120))
        assertFalse(UploadProgress.canResume(UploadStatus.FAILED, 0, 120))
        assertFalse(UploadProgress.canResume(UploadStatus.FAILED, 120, 120))
        assertFalse(UploadProgress.canResume(UploadStatus.WAITING_JIMI, 24, 120))
    }

    @Test
    fun statusNoteNeverEmpty() {
        for (s in UploadStatus.entries) {
            assertTrue(UploadProgress.statusNote(s, 0, null).isNotBlank())
        }
        assertEquals("토큰 오류", UploadProgress.statusNote(UploadStatus.FAILED, 0, "토큰 오류"))
    }
}
