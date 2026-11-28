package com.kimdongyun.jimigallery

import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import com.kimdongyun.jimigallery.core.UploadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * 지미 탭이 진행 상황을 실제로 보여 주는지 확인한다.
 * - 저장된 진행 상태(35/120 등)가 화면에 그대로 복원되는지
 * - 업로드 도중 앱이 죽었으면 '이어서 업로드' 가능한 중단 상태로 바뀌는지
 * - 지미 분류 대기·정리안 도착 문구가 나오는지
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JimiProgressUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 스모크 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    private fun allTexts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) v.text?.toString()?.let { out.add(it) }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun openJimiTab(): MainActivity {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<TextView>(R.id.tab3).performClick()
        return activity
    }

    private fun textsOf(activity: MainActivity): List<String> =
        allTexts(activity.findViewById<ViewGroup>(R.id.content))

    @Test
    fun jobStoreKeepsProgressAcrossRestart() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.save(
            JimiJob(status = UploadStatus.WAITING_JIMI, sessionId = "s-test", total = 120, done = 120)
                .withPlan(120, 7, "가족 40 · 일상 60")
        )
        val again = JimiJobStore(RuntimeEnvironment.getApplication()).load()
        assertEquals(UploadStatus.READY, again.status)
        assertEquals(120, again.total)
        assertEquals(7, again.planFolders)
        store.clear()
    }

    @Test
    fun jimiTabShowsWaitingStateWithCounts() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.save(JimiJob(status = UploadStatus.WAITING_JIMI, sessionId = "s-test", total = 120, done = 120, serverCount = 120))
        val activity = openJimiTab()
        val texts = textsOf(activity)
        assertTrue(
            "진행 카드에 건수·퍼센트가 보여야 합니다: $texts",
            texts.any { it == "120 / 120장 (100%)" }
        )
        assertTrue(
            "지미 분류 대기 문구가 보여야 합니다: $texts",
            texts.any { it.startsWith("업로드 완료 · 지미가 분류표 작성 대기 중") }
        )
        store.clear()
    }

    @Test
    fun staleUploadingStateBecomesResumableFailure() {        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.save(JimiJob(status = UploadStatus.UPLOADING, sessionId = "s-test", total = 120, done = 35))
        store.saveJobIds(listOf(1L, 2L, 3L))
        val activity = openJimiTab()
        val job = store.load()
        assertEquals(UploadStatus.FAILED, job.status)
        assertTrue(job.error?.contains("중단") == true)
        val texts = textsOf(activity)
        assertTrue("멈춘 지점을 보여야 합니다: $texts", texts.any { it == "35 / 120장 (29%)" })
        assertTrue("이어서 업로드 버튼이 있어야 합니다: $texts", texts.any { it.startsWith("이어서 업로드") })
        store.clear()
    }

    /** v1.0.2 회귀 방지: 0장 업로드는 '100% 완료'가 아니라 실패로 보여야 한다. */
    @Test
    fun zeroUploadShowsFailureNotComplete() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        val reason = "사진을 1장도 올리지 못했습니다 (총 120장 중 0장 성공). " +
            "원인: \"IMG_0001.heic\"(image/heic) ImageDecoder DecodeException: unsupported"
        store.save(
            JimiJob(
                status = UploadStatus.FAILED,
                sessionId = "s-test",
                total = 120,
                done = 0,
                failed = 120,
                error = reason
            )
        )
        val activity = openJimiTab()
        val texts = textsOf(activity)
        assertFalse("완료(100%)로 보이면 안 됩니다: $texts", texts.any { it == "120 / 120장 (100%)" })
        assertTrue("진행률이 0장으로 보여야 합니다: $texts", texts.any { it == "0 / 120장 (0%)" })
        assertTrue("중단 상태로 보여야 합니다: $texts", texts.any { it.startsWith("업로드 중단") })
        assertTrue("실패 이유가 화면에 있어야 합니다: $texts", texts.any { it.contains("1장도 올리지 못했습니다") })
        store.clear()
    }

    /** v1.0.3: SD 카드 정리가 백그라운드에서 도는 동안 진행 카드에 복사 진행률·폴더가 보이는지. */
    @Test
    fun applyingStateShowsCopyProgressAndFolder() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.clear()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        // onResume 이 끝난 뒤에 저장한다(앱이 죽은 상태가 아니라 '지금 복사 중'을 보는 상황).
        store.save(
            JimiJob(
                status = UploadStatus.APPLYING,
                op = JimiJob.OP_APPLY,
                sessionId = "s-test",
                total = 4683,
                done = 12,
                currentFolder = "01 가족·생활 2016-2017"
            )
        )
        activity.findViewById<TextView>(R.id.tab3).performClick()
        val texts = textsOf(activity)
        assertTrue("복사 진행률이 보여야 합니다: $texts", texts.any { it == "12 / 4683장 (0%)" })
        assertTrue(
            "지금 복사 중인 폴더가 보여야 합니다: $texts",
            texts.any { it.contains("SD 카드로 복사 중") && it.contains("01 가족·생활 2016-2017") }
        )
        assertTrue("상태 이름이 '복사 중'이어야 합니다: $texts", texts.any { it == "복사 중" })
        assertTrue("멈추기 버튼이 있어야 합니다: $texts", texts.any { it == "복사 멈추기" })
        store.clear()
        controller.pause().stop().destroy()
    }

    /** 복사가 백그라운드에서 끝난 뒤 앱을 다시 열면 '원본 정리(삭제 확인창)' 버튼이 바로 보여야 한다. */
    @Test
    fun pendingDeleteCardAppearsAfterBackgroundApply() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.clear()
        store.savePendingDeleteIds(listOf(11L, 12L, 13L))
        store.save(
            JimiJob(
                status = UploadStatus.APPLIED,
                op = JimiJob.OP_APPLY,
                total = 4683,
                done = 4680,
                planSummary = "SD 카드 복사 완료 · 4680장 SD 카드에 정리됨"
            )
        )
        val activity = openJimiTab()
        val texts = textsOf(activity)
        assertTrue(
            "원본 정리 카드가 보여야 합니다: $texts",
            texts.any { it.startsWith("원본 정리 — SD 카드 복사 완료") }
        )
        assertTrue(
            "지울 장수가 보여야 합니다: $texts",
            texts.any { it.contains("원본 3장") }
        )
        assertTrue(
            "원본 정리 버튼이 있어야 합니다: $texts",
            texts.any { it == "원본 정리 (삭제 확인창) (3장)" }
        )
        store.clear()
        store.clearPendingDelete()
    }

    /** 전부 SD 카드 안에서 바로 옮겨 지울 원본이 없으면 원본 정리 버튼이 뜨지 않는다. */
    @Test
    fun noPendingDeleteMeansNoCleanupButton() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.clear()
        store.clearPendingDelete()
        store.save(JimiJob(status = UploadStatus.APPLIED, op = JimiJob.OP_APPLY, total = 10, done = 10))
        val activity = openJimiTab()
        val texts = textsOf(activity)
        assertFalse("원본 정리 버튼이 없어야 합니다: $texts", texts.any { it.startsWith("원본 정리") })
        store.clear()
    }

    /** 복사 중이던 채로 앱이 죽었으면 '적용 다시(이어서)'로 복구한다(중복 없이 이어서 하는 경로). */
    @Test
    fun staleApplyingStateBecomesRetry() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
        store.clear()
        store.save(JimiJob(status = UploadStatus.APPLYING, op = JimiJob.OP_APPLY, total = 4683, done = 1200))
        // 다른 테스트의 서비스가 아직 살아 있으면 중단 판정이 다를 수 있어 잠깐 기다린다.
        val deadline = System.currentTimeMillis() + 3000
        while (JimiApplyService.running && System.currentTimeMillis() < deadline) Thread.sleep(20)
        val activity = openJimiTab()
        val job = store.load()
        assertEquals(UploadStatus.FAILED, job.status)
        assertTrue(job.error?.contains("이미 복사된 사진은 건너뛰고") == true)
        val texts = textsOf(activity)
        assertTrue("다시 적용 버튼이 있어야 합니다: $texts", texts.any { it.startsWith("SD 카드에 적용 다시") })
        store.clear()
    }
}


/**
 * 백그라운드 업로드 서비스가 실제로 뜰 수 있는지(포그라운드 알림을 걸고 돌다가
 * 오류를 상태로 남기는지)를 확인한다. 네트워크 없이도 도는 경로(토큰 없음)로 시험한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JimiUploadServiceUiSmokeTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 서비스 스모크 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    @Test
    fun missingTokenStopsWithClearStateInsteadOfCrashing() {
        val ctx = RuntimeEnvironment.getApplication()
        AppPrefs(ctx).apiToken = ""
        val store = JimiJobStore(ctx)
        store.clear()

        val intent = android.content.Intent(ctx, JimiUploadService::class.java)
            .setAction(JimiUploadService.ACTION_START)
            .putExtra(JimiUploadService.EXTRA_IDS, longArrayOf(11L, 12L))
        val controller = Robolectric.buildService(JimiUploadService::class.java, intent).create()
        controller.startCommand(0, 0)

        var job = store.load()
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline && job.status != UploadStatus.FAILED) {
            Thread.sleep(50)
            job = store.load()
        }
        assertEquals(UploadStatus.FAILED, job.status)
        assertTrue("오류 이유를 남겨야 합니다: ${job.error}", job.error?.contains("토큰") == true)

        controller.destroy()
        store.clear()
    }
}
