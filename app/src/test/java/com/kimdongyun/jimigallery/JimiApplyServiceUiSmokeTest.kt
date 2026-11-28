package com.kimdongyun.jimigallery

import android.content.Intent
import com.kimdongyun.jimigallery.core.UploadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * SD 카드 정리 서비스가 실제로 뜰 수 있는지(포그라운드 알림을 걸고 돌다가
 * 오류를 상태로 남기는지)를 확인한다. 네트워크 없이도 도는 경로(정리안 없음)로 시험한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JimiApplyServiceUiSmokeTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 서비스 스모크 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    @Test
    fun missingPlanStopsWithClearStateInsteadOfCrashing() {
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = AppPrefs(ctx)
        prefs.lastPlanJson = null
        prefs.treeUri = null
        val store = JimiJobStore(ctx)
        store.clear()
        store.clearPendingDelete()

        val intent = Intent(ctx, JimiApplyService::class.java)
            .setAction(JimiApplyService.ACTION_START)
        val controller = Robolectric.buildService(JimiApplyService::class.java, intent).create()
        controller.startCommand(0, 0)

        var job = store.load()
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline && job.status != UploadStatus.FAILED) {
            Thread.sleep(50)
            job = store.load()
        }
        assertEquals(UploadStatus.FAILED, job.status)
        assertTrue("정리안 안내가 남아야 합니다: ${job.error}", job.error?.contains("정리안") == true)
        assertTrue("SD 카드 적용 작업으로 기록돼야 합니다", job.isApplyOp)

        val stop = System.currentTimeMillis() + 3000
        while (JimiApplyService.running && System.currentTimeMillis() < stop) Thread.sleep(20)
        controller.destroy()
        store.clear()
    }
}
