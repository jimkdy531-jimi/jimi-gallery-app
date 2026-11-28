package com.kimdongyun.jimigallery

import android.widget.TextView
import android.view.View
import android.view.ViewGroup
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
    fun staleUploadingStateBecomesResumableFailure() {
        val store = JimiJobStore(RuntimeEnvironment.getApplication())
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
}
