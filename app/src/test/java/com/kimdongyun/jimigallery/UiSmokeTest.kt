package com.kimdongyun.jimigallery

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 앱 화면이 실제로 만들어지는지(크래시 없이 onCreate·탭 전환이 도는지) 확인하는 스모크 테스트.
 * Robolectric 실행 jar(ROBOLECTRIC_JAR_DIR)가 준비된 환경에서만 돈다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiSmokeTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 스모크 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    @Test
    fun mainActivityOpensEveryTab() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity.findViewById<View>(R.id.content))
        assertNotNull(activity.findViewById<View>(R.id.statusText))

        for (id in listOf(R.id.tab0, R.id.tab1, R.id.tab2, R.id.tab3)) {
            val tab = activity.findViewById<TextView>(id)
            tab.performClick()
        }
        // 다시 사진 탭
        activity.findViewById<TextView>(R.id.tab0).performClick()
        assertTrue((activity.findViewById<View>(R.id.content) as ViewGroup).childCount > 0)
        controller.pause().stop().destroy()
    }

    @Test
    fun settingsActivityOpens() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity.findViewById<View>(android.R.id.content))
        val root = activity.window.decorView.findViewById<View>(android.R.id.content) as ViewGroup
        assertTrue(root.childCount > 0)
        controller.pause().stop().destroy()
    }

    @Test
    fun photoActivityWithUnknownIdDoesNotCrash() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val intent = android.content.Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 999999L)
            .putExtra("photo_ids", longArrayOf(999999L))
        val controller = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup()
        assertNotNull(controller.get().window.decorView)
        controller.pause().stop().destroy()
    }
}
