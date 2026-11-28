package com.kimdongyun.jimigallery

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
 * '지미' 탭이 지금 상태에서 할 일 한 가지만 보여 주는지(v1.0.4 단순화) 확인한다.
 * - 상태별 메인 버튼이 정확히 하나인지
 * - 진행 중에는 진행률·현재 폴더가 보이는지
 * - 복사가 백그라운드에서 끝난 뒤 '남은 옛날 원본 정리하기'가 바로 보이는지
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JimiProgressUiTest {

    private val planJson = """
        {"plan":{"summary":"가족 사진 중심","created_at":"2026-11-28T15:37:53Z","items":[
          {"id":"1","folder":"가족","action":"move"},
          {"id":"2","folder":"가족","action":"move"},
          {"id":"3","folder":"일상","action":"move"},
          {"id":"4","folder":"일상","action":"delete"}
        ]}}
    """.trimIndent()

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 스모크 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    private fun setupPrefs(token: String = "test-token") {
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = AppPrefs(ctx)
        prefs.apiToken = token
        prefs.lastPlanJson = null
        prefs.sessionId = null
        val store = JimiJobStore(ctx)
        store.clear()
        store.clearPendingDelete()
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

    private fun jobStore(): JimiJobStore = JimiJobStore(RuntimeEnvironment.getApplication())

    private fun prefs(): AppPrefs = AppPrefs(RuntimeEnvironment.getApplication())

    @Test
    fun jobStoreKeepsProgressAcrossRestart() {
        setupPrefs()
        val store = jobStore()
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

    /** 처음 상태: 버튼은 '지미에게 정리 맡기기' 하나뿐(중복 버튼 없음). */
    @Test
    fun idleShowsSingleStartAction() {
        setupPrefs()
        val texts = textsOf(openJimiTab())
        assertTrue("시작 버튼이 있어야 합니다: $texts", texts.any { it.startsWith("지미에게 정리 맡기기") })
        assertFalse("업로드 전에는 적용 버튼이 없어야 합니다: $texts", texts.any { it == "SD 카드에 적용" })
        assertFalse("정리안 불러오기 버튼은 없앴습니다: $texts", texts.any { it == "정리안 불러오기" })
        assertTrue("진행 카드가 있어야 합니다: $texts", texts.any { it == "지미 정리" })
    }

    @Test
    fun jimiTabShowsWaitingStateWithCounts() {
        setupPrefs()
        jobStore().save(
            JimiJob(
                status = UploadStatus.WAITING_JIMI,
                sessionId = "s-test",
                total = 120,
                done = 120,
                serverCount = 120
            )
        )
        val texts = textsOf(openJimiTab())
        assertTrue(
            "지미 분류 대기 문구가 보여야 합니다: $texts",
            texts.any { it.startsWith("업로드 완료 · 지미가 분류표 작성 대기 중") }
        )
        assertTrue("정리안 확인 버튼: $texts", texts.any { it == "정리안 지금 확인" })
        assertTrue("자동 확인 안내: $texts", texts.any { it.contains("알아서 확인하고 정리안") })
    }

    /** 정리안 도착: 'SD 카드에 적용'이 메인, '미리보기'가 보조. */
    @Test
    fun readyShowsApplyAsMainAction() {
        setupPrefs()
        prefs().lastPlanJson = planJson
        jobStore().save(
            JimiJob(
                status = UploadStatus.READY,
                sessionId = "s-test",
                total = 4,
                done = 4,
                planTotal = 4,
                planFolders = 2,
                serverCount = 4
            )
        )
        val texts = textsOf(openJimiTab())
        assertTrue("적용 버튼이 있어야 합니다: $texts", texts.contains("SD 카드에 적용"))
        assertEquals("적용 버튼은 하나여야 합니다: $texts", 1, texts.count { it == "SD 카드에 적용" })
        assertTrue("미리보기 버튼: $texts", texts.any { it == "미리보기" })
        assertTrue("정리안 요약: $texts", texts.any { it.contains("대상 4장") })
        assertFalse("정리안 불러오기 중복 버튼은 없앴습니다: $texts", texts.any { it == "정리안 불러오기" })
    }

    @Test
    fun staleUploadingStateBecomesResumableFailure() {
        setupPrefs()
        jobStore().save(JimiJob(status = UploadStatus.UPLOADING, sessionId = "s-test", total = 120, done = 35))
        jobStore().saveJobIds(listOf(1L, 2L, 3L))
        val activity = openJimiTab()
        val job = jobStore().load()
        assertEquals(UploadStatus.FAILED, job.status)
        assertTrue(job.error?.contains("중단") == true)
        val texts = textsOf(activity)
        assertTrue("멈춘 지점을 보여야 합니다: $texts", texts.any { it == "35 / 120장 (29%)" })
        assertTrue("이어서 하기 버튼이 있어야 합니다: $texts", texts.any { it == "이어서 하기" })
        assertTrue("처음부터 버튼도 보조로 있어야 합니다: $texts", texts.any { it == "처음부터 다시 하기" })
    }

    /** v1.0.2 회귀 방지: 0장 업로드는 '100% 완료'가 아니라 실패로 보여야 한다. */
    @Test
    fun zeroUploadShowsFailureNotComplete() {
        setupPrefs()
        val reason = "사진을 1장도 올리지 못했습니다 (총 120장 중 0장 성공). " +
            "원인: \"IMG_0001.heic\"(image/heic) ImageDecoder DecodeException: unsupported"
        jobStore().save(
            JimiJob(
                status = UploadStatus.FAILED,
                sessionId = "s-test",
                total = 120,
                done = 0,
                failed = 120,
                error = reason
            )
        )
        val texts = textsOf(openJimiTab())
        assertFalse("완료(100%)로 보이면 안 됩니다: $texts", texts.any { it == "120 / 120장 (100%)" })
        assertTrue("진행률이 0장으로 보여야 합니다: $texts", texts.any { it == "0 / 120장 (0%)" })
        assertTrue("중단 상태로 보여야 합니다: $texts", texts.any { it.startsWith("업로드 중단") })
        assertTrue("실패 이유가 화면에 있어야 합니다: $texts", texts.any { it.contains("1장도 올리지 못했습니다") })
        assertTrue("처음부터 다시 하기 버튼: $texts", texts.any { it == "처음부터 다시 하기" })
    }

    /** v1.0.3: SD 카드 정리가 백그라운드에서 도는 동안 진행 카드에 복사 진행률·폴더가 보이는지. */
    @Test
    fun applyingStateShowsCopyProgressAndFolder() {
        setupPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        // onResume 이 끝난 뒤에 저장한다(앱이 죽은 상태가 아니라 '지금 복사 중'을 보는 상황).
        jobStore().save(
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
        assertTrue("중단 버튼이 있어야 합니다: $texts", texts.any { it == "적용 중단" })
        controller.pause().stop().destroy()
    }

    /** 복사가 백그라운드에서 끝난 뒤 앱을 다시 열면 '남은 옛날 원본 정리하기'가 바로 보여야 한다. */
    @Test
    fun pendingDeleteCardAppearsAfterBackgroundApply() {
        setupPrefs()
        jobStore().savePendingDeleteIds(listOf(11L, 12L, 13L))
        jobStore().save(
            JimiJob(
                status = UploadStatus.APPLIED,
                op = JimiJob.OP_APPLY,
                total = 4683,
                done = 4680,
                planSummary = "SD 카드 복사 완료 · 4680장 SD 카드에 정리됨"
            )
        )
        val texts = textsOf(openJimiTab())
        assertTrue(
            "남은 원본 정리 버튼이 있어야 합니다: $texts",
            texts.any { it == "남은 옛날 원본 정리하기 (3장)" }
        )
        assertTrue(
            "지울 장수가 안내에 보여야 합니다: $texts",
            texts.any { it.contains("원본 3장이 남아 있습니다") }
        )
        assertTrue(
            "완료 요약이 보여야 합니다: $texts",
            texts.any { it.contains("SD 카드 복사 완료 · 4680장") }
        )
    }

    /** 전부 SD 카드 안에서 바로 옮겨 지울 원본이 없으면 정리 버튼 대신 '새로 정리 맡기기'. */
    @Test
    fun appliedWithoutPendingOffersFreshStart() {
        setupPrefs()
        jobStore().save(
            JimiJob(
                status = UploadStatus.APPLIED,
                op = JimiJob.OP_APPLY,
                total = 10,
                done = 10,
                planSummary = "SD 카드 복사 완료 · 10장 SD 카드에 정리됨"
            )
        )
        val texts = textsOf(openJimiTab())
        assertFalse("원본 정리 버튼이 없어야 합니다: $texts", texts.any { it.startsWith("남은 옛날 원본") })
        assertTrue("새로 시작 버튼: $texts", texts.any { it == "새로 정리 맡기기" })
        assertTrue("남은 원본 없음 안내: $texts", texts.any { it.contains("지울 원본도 남아 있지 않습니다") })
    }

    /** 복사 중이던 채로 앱이 죽었으면 '이어서 하기'로 복구한다(중복 없이 이어서 하는 경로). */
    @Test
    fun staleApplyingStateBecomesRetry() {
        setupPrefs()
        jobStore().save(JimiJob(status = UploadStatus.APPLYING, op = JimiJob.OP_APPLY, total = 4683, done = 1200))
        // 다른 테스트의 서비스가 아직 살아 있으면 중단 판정이 다를 수 있어 잠깐 기다린다.
        val deadline = System.currentTimeMillis() + 3000
        while (JimiApplyService.running && System.currentTimeMillis() < deadline) Thread.sleep(20)
        val activity = openJimiTab()
        val job = jobStore().load()
        assertEquals(UploadStatus.FAILED, job.status)
        assertTrue(job.error?.contains("이미 복사된 사진은 건너뛰고") == true)
        val texts = textsOf(activity)
        assertTrue("이어서 하기 버튼이 있어야 합니다: $texts", texts.any { it == "이어서 하기" })
    }

    /** 서버 연결 카드는 설정으로 옮기고, 토큰이 없을 때만 맨 위에 한 줄 안내를 띄운다. */
    @Test
    fun serverBannerOnlyWhenTokenMissing() {
        setupPrefs(token = "")
        val texts = textsOf(openJimiTab())
        assertTrue(
            "토큰이 없으면 서버 연결 안내가 보여야 합니다: $texts",
            texts.any { it.startsWith("서버 연결 필요") }
        )
        assertFalse("서버 연결 카드는 설정으로 옮겼습니다: $texts", texts.any { it == "서버 연결" })

        setupPrefs(token = "test-token")
        val texts2 = textsOf(openJimiTab())
        assertFalse(
            "토큰이 있으면 안내가 없어야 합니다: $texts2",
            texts2.any { it.startsWith("서버 연결 필요") }
        )
    }

    /** 중요 ★ 사진이 없으면 드라이브 백업은 한 줄로 접힌다. */
    @Test
    fun driveCardCollapsedWhenNoImportantPhotos() {
        setupPrefs()
        val texts = textsOf(openJimiTab())
        assertTrue(
            "드라이브 백업은 한 줄로 접혀야 합니다: $texts",
            texts.any { it.startsWith("중요 ★ 사진 드라이브 백업") && it.contains("없습니다") }
        )
        assertFalse(
            "접힌 상태에서는 백업 버튼이 없어야 합니다: $texts",
            texts.any { it == "지미에게 드라이브 백업" }
        )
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
