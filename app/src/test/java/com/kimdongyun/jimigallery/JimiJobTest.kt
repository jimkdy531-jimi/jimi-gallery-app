package com.kimdongyun.jimigallery

import com.kimdongyun.jimigallery.core.UploadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 진행 카드에 쓰는 값 계산(Android 없이 도는 부분). */
class JimiJobTest {

    @Test
    fun barPercentFollowsStatus() {
        assertEquals(0, JimiJob().barPercent)
        assertEquals(50, JimiJob(status = UploadStatus.APPLYING, total = 100, done = 50).barPercent)
        assertEquals(29, JimiJob(status = UploadStatus.UPLOADING, total = 120, done = 35).barPercent)
        assertEquals(29, JimiJob(status = UploadStatus.FAILED, total = 120, done = 35).barPercent)
        assertEquals(100, JimiJob(status = UploadStatus.APPLIED, total = 120, done = 120).barPercent)
        assertEquals(100, JimiJob(status = UploadStatus.READY, total = 120, done = 120).barPercent)
    }

    @Test
    fun applyOperationIsRecognised() {
        val job = JimiJob(status = UploadStatus.APPLYING, op = JimiJob.OP_APPLY, total = 4683, done = 12)
        assertTrue(job.isApplyOp)
        assertTrue(job.isApplying)
        assertFalse(job.isUploading)
        // 예전(1.0.2) 저장값에는 op 가 없다 — 업로드로 본다.
        assertEquals(JimiJob.OP_UPLOAD, JimiJob().op)
        assertFalse(JimiJob().isApplyOp)
    }
}
