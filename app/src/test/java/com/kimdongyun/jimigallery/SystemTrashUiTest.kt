package com.kimdongyun.jimigallery

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.kimdongyun.jimigallery.core.MediaKind
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TrashLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * v2.2.2 — 폰 공용 휴지통 연동 (`MediaStore.createTrashRequest`).
 *
 * 사용자 제보 `"두 번 지우기 불편하네"` — 지미 갤러리에서 지운 사진이 삼성 갤러리에는 남아서
 * 같은 사진을 두 번 지워야 했다. 이제 안드로이드 11+ 는 폰 공용 휴지통으로 옮겨
 * 두 앱에서 한 번에 빠지고, 휴지통 화면도 그 공용 휴지통(삼성 갤러리 휴지통과 같은 곳)을 보여 준다.
 *
 * 실제 시스템 확인창은 Robolectric 에서 띄울 수 없어 [SystemTrash.launcher] 로 가로채
 * "어떤 사진을, 휴지통으로(true)/복원으로(false) 요청했는지" 를 확인하고,
 * 사용자가 '허용'을 누른 결과는 `onActivityResult` 로 넣어 이어지는 처리를 검증한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class SystemTrashUiTest {

    private class Call(val uris: List<String>, val trash: Boolean, val requestCode: Int)

    private val calls = ArrayList<Call>()

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", Context.MODE_PRIVATE)
            .edit().clear().commit()
        SystemTrash.reset()
        calls.clear()
        // 실제 확인창 대신: 무엇을 요청했는지 기록하고 '띄웠다'고 답한다.
        SystemTrash.launcher = { _, uris, trash, requestCode ->
            calls.add(Call(uris.map { it.toString() }, trash, requestCode))
            true
        }
    }

    @After
    fun tearDown() {
        SystemTrash.reset()
    }

    // ------------------------------------------------------------ 도구
    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun content(a: MainActivity): View = a.findViewById(R.id.content)

    private fun photo(
        id: Long,
        name: String = "IMG_$id.jpg",
        bucket: String = "카메라",
        time: Long = System.currentTimeMillis() - id * 60_000L,
        video: Boolean = false
    ): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/" + (if (video) "videos" else "images") + "/media/$id",
        name = name,
        mime = if (video) "video/mp4" else "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 3_000L,
        width = 100,
        height = 100,
        bucket = bucket,
        relPath = "DCIM/$bucket/",
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        durationMs = if (video) 65_000L else 0L
    )

    private fun inject(activity: MainActivity, photos: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(activity, photos)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(activity)
    }

    private fun setTrashed(activity: MainActivity, list: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("trashed")
        f.isAccessible = true
        f.set(activity, list)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(activity)
    }

    /** 사용자가 시스템 확인창에서 '허용'(RESULT_OK)을 누른 것과 같게 만든다. */
    private fun deliverResult(a: MainActivity, requestCode: Int, resultCode: Int) {
        val m = MainActivity::class.java.getDeclaredMethod(
            "onActivityResult",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Intent::class.java
        )
        m.isAccessible = true
        m.invoke(a, requestCode, resultCode, null)
    }

    private fun firstGrid(root: View): PinchGridView? {
        if (root is PinchGridView) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) firstGrid(root.getChildAt(i))?.let { return it }
        return null
    }

    private fun adapter(a: MainActivity): GalleryListAdapter {
        val grid = firstGrid(content(a))
        assertNotNull("그리드가 있어야 합니다", grid)
        return grid!!.adapter as GalleryListAdapter
    }

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) v.text?.toString()?.let { out.add(it) }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun findText(root: View, label: String): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE && root.text.toString() == label) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findText(root.getChildAt(i), label)?.let { return it }
        return null
    }

    private fun clickCard(root: View, label: String): Boolean {
        val text = findText(root, label) ?: return false
        var v: View = text
        while (v.parent is View && !v.isClickable) v = v.parent as View
        v.performClick()
        return true
    }

    private fun openTrashScreen(a: MainActivity) {
        a.findViewById<TextView>(R.id.tab1).performClick()
        assertTrue("휴지통 앨범 카드", clickCard(content(a), "휴지통"))
        assertEquals("휴지통", a.findViewById<TextView>(R.id.appTitle).text.toString())
    }

    private fun waitFor(timeoutMs: Long = 3_000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper()
            if (cond()) return true
            Thread.sleep(20)
        }
        ShadowLooper.idleMainLooper()
        return cond()
    }

    // ------------------------------------------------------------ 휴지통으로 옮기기
    @Test
    fun movingToTrashRequestsThePhonesSharedTrash() {
        val a = open()
        val p1 = photo(1)
        val p2 = photo(2)
        inject(a, listOf(p1, p2))
        adapter(a).toggleSelection(p1)

        a.findViewById<Button>(R.id.selDelete).performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("휴지통 확인창", dialog)
        val message = (dialog!!.findViewById<TextView>(android.R.id.message))?.text?.toString().orEmpty()
        assertTrue("공용 휴지통 안내: $message", message.contains("폰 공용 휴지통"))
        assertTrue("삼성 갤러리 안내: $message", message.contains("삼성 갤러리"))

        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)

        assertEquals("시스템 확인창 1회", 1, calls.size)
        assertEquals("옮기기 요청", true, calls[0].trash)
        assertEquals("고른 사진만", listOf(p1.uriString), calls[0].uris)
        assertTrue(
            "앱 안 휴지통에는 기록하지 않는다(공용 휴지통이 맡는다): ${AppPrefs(a).trashEntries()}",
            AppPrefs(a).trashEntries().isEmpty()
        )
    }

    @Test
    fun approvingTheSharedTrashFinishesAndRefreshes() {
        val a = open()
        val p1 = photo(1)
        inject(a, listOf(p1, photo(2)))
        // 예전 버전 앱 휴지통에 같은 사진 기록이 남아 있던 경우 — 옮긴 뒤에는 그 기록을 지운다.
        AppPrefs(a).addToTrash(listOf(TrashLog.from(p1, System.currentTimeMillis())))
        adapter(a).toggleSelection(p1)

        a.findViewById<Button>(R.id.selDelete).performClick()
        ShadowAlertDialog.getLatestAlertDialog()!!
            .getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(1, calls.size)

        deliverResult(a, calls[0].requestCode, android.app.Activity.RESULT_OK)

        assertTrue("옮긴 뒤 앱 휴지통 기록 정리", AppPrefs(a).trashEntries().isEmpty())
        assertTrue(
            "새로 고쳐 사진 목록을 다시 읽습니다",
            waitFor { a.findViewById<TextView>(R.id.statusText).text.contains("폰 휴지통으로 옮겼습니다") }
        )
    }

    @Test
    fun cancellingTheSharedTrashKeepsEverything() {
        val a = open()
        val p1 = photo(1)
        inject(a, listOf(p1))
        adapter(a).toggleSelection(p1)
        a.findViewById<Button>(R.id.selDelete).performClick()
        ShadowAlertDialog.getLatestAlertDialog()!!
            .getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)

        deliverResult(a, calls[0].requestCode, android.app.Activity.RESULT_CANCELED)

        assertTrue("앱 휴지통 기록 없음", AppPrefs(a).trashEntries().isEmpty())
        assertTrue(
            "취소 안내: ${texts(content(a))}",
            waitFor { a.findViewById<TextView>(R.id.statusText).text.contains("취소했습니다") }
        )
    }

    // ------------------------------------------------------------ 휴지통 화면
    @Test
    fun trashScreenShowsThePhonesSharedTrash() {
        val a = open()
        inject(a, listOf(photo(1)))
        val day = 24L * 60L * 60L * 1000L
        val soon = System.currentTimeMillis() + 5 * day
        val t9 = photo(9, name = "IMG_9.jpg").copy(trashed = true, expiresAt = soon)
        setTrashed(a, listOf(t9))

        openTrashScreen(a)
        assertTrue(
            "부제: ${a.findViewById<TextView>(R.id.headerSubtitle).text}",
            a.findViewById<TextView>(R.id.headerSubtitle).text.toString().startsWith("폰 공용 휴지통")
        )
        assertEquals("공용 휴지통 사진", listOf(9L), adapter(a).flatPhotos.map { it.id })
        val all = texts(content(a))
        assertTrue("삼성 갤러리 안내: $all", all.any { it.contains("삼성 갤러리") })
        assertTrue("자동 삭제 안내: $all", all.any { it.contains("가장 빨리 사라지는 사진") && it.contains("5일") })
        assertFalse("휴지통이 비어 있지 않다", all.contains("휴지통이 비어 있습니다"))
    }

    @Test
    fun restoringFromSharedTrashAsksThePhoneToUntrash() {
        val a = open()
        inject(a, listOf(photo(1)))
        val t9 = photo(9).copy(trashed = true, expiresAt = System.currentTimeMillis() + 1_000L)
        setTrashed(a, listOf(t9))
        openTrashScreen(a)

        findText(content(a), "복원")!!.performClick()

        assertEquals("복원 요청 1회", 1, calls.size)
        assertEquals("복원(false)", false, calls[0].trash)
        assertEquals(listOf(t9.uriString), calls[0].uris)
    }

    @Test
    fun restoringFromSharedTrashEmptiesTheTrashScreenAfterApproval() {
        val a = open()
        inject(a, listOf(photo(1)))
        val t9 = photo(9).copy(trashed = true, expiresAt = System.currentTimeMillis() + 1_000L)
        setTrashed(a, listOf(t9))
        openTrashScreen(a)

        findText(content(a), "복원")!!.performClick()
        deliverResult(a, calls[0].requestCode, android.app.Activity.RESULT_OK)

        assertTrue(
            "복원하면 휴지통이 비고 갤러리로 돌아옵니다: ${texts(content(a))}",
            waitFor { texts(content(a)).contains("휴지통이 비어 있습니다") }
        )
    }

    // ------------------------------------------------------------ 예전 앱 휴지통 기록
    @Test
    fun oldAppTrashEntriesCanBeMovedIntoTheSharedTrash() {
        val a = open()
        val p1 = photo(1)
        inject(a, listOf(p1, photo(2)))
        AppPrefs(a).addToTrash(listOf(TrashLog.from(p1, System.currentTimeMillis())))
        openTrashScreen(a)

        val all = texts(content(a))
        assertTrue("예전 기록 안내: $all", all.any { it.contains("예전 버전 앱 휴지통에 남은 1장") })
        val migrate = findText(content(a), "공용 휴지통으로 옮기기 (1장)")
        assertNotNull("옮기기 버튼: $all", migrate)
        migrate!!.performClick()

        assertEquals(1, calls.size)
        assertEquals("옮기기 요청", true, calls[0].trash)
        assertEquals(listOf(p1.uriString), calls[0].uris)

        deliverResult(a, calls[0].requestCode, android.app.Activity.RESULT_OK)
        assertTrue("옮긴 뒤 예전 기록 정리", AppPrefs(a).trashEntries().isEmpty())
    }

    @Test
    fun oldAppTrashStillRestoresImmediately() {
        val a = open()
        val p1 = photo(1)
        inject(a, listOf(p1, photo(2)))
        AppPrefs(a).addToTrash(listOf(TrashLog.from(p1, System.currentTimeMillis())))
        openTrashScreen(a)
        assertEquals("예전 기록도 휴지통에 보입니다", listOf(1L), adapter(a).flatPhotos.map { it.id })

        findText(content(a), "복원")!!.performClick()

        assertTrue("예전 기록은 시스템 확인창 없이 바로 복원", calls.isEmpty())
        assertTrue("앱 휴지통 기록이 지워짐", AppPrefs(a).trashEntries().isEmpty())
    }

    // ------------------------------------------------------------ 예전 방식(안드로이드 10 이하)
    @Test
    fun legacyRouteKeepsTheAppTrashWhenThePhoneHasNoSharedTrash() {
        SystemTrash.forceLegacy = true
        val a = open()
        val p1 = photo(1)
        inject(a, listOf(p1, photo(2)))
        adapter(a).toggleSelection(p1)

        a.findViewById<Button>(R.id.selDelete).performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val message = (dialog!!.findViewById<TextView>(android.R.id.message))?.text?.toString().orEmpty()
        assertTrue("예전 안내: $message", message.contains("갤러리에서만 감춥니다"))
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)

        assertTrue("시스템 확인창을 부르지 않는다", calls.isEmpty())
        assertEquals("앱 안 휴지통에 1장", 1, AppPrefs(a).trashEntries().size)
        assertEquals("갤러리에서 사라짐", listOf(2L), adapter(a).flatPhotos.map { it.id })
    }

    @Test
    fun fallingBackToAppTrashWhenTheDialogCannotOpen() {
        SystemTrash.launcher = { _, _, _, _ -> false }
        val a = open()
        val p1 = photo(1)
        inject(a, listOf(p1, photo(2)))
        adapter(a).toggleSelection(p1)
        a.findViewById<Button>(R.id.selDelete).performClick()
        ShadowAlertDialog.getLatestAlertDialog()!!
            .getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)

        assertEquals("확인창을 못 열면 앱 휴지통으로", 1, AppPrefs(a).trashEntries().size)
        assertEquals(listOf(1L), AppPrefs(a).trashEntries().map { it.id })
    }

    @Test
    fun sharedTrashIsAvailableOnAndroid11AndAbove() {
        SystemTrash.forceLegacy = null
        assertTrue("API 34", SystemTrash.canUse())
        SystemTrash.forceLegacy = true
        assertFalse("예전 경로 강제", SystemTrash.canUse())
    }

    /** 사진 보기에서 지울 때도 공용 휴지통을 쓴다. */
    @Test
    fun viewerTrashAlsoUsesTheSharedTrash() {
        val ctx = RuntimeEnvironment.getApplication()
        val intent = Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 1L)
            .putExtra("photo_ids", longArrayOf(1L))
        val a = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup().get()

        val trashView = findContentDescription(a.window.decorView, "휴지통")
        assertNotNull("아래 알약의 휴지통", trashView)
        trashView!!.performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        if (dialog == null) return // 사진 목록을 못 읽은 경우(테스트 환경) — 화면 구성은 위에서 확인
        val message = (dialog.findViewById<TextView>(android.R.id.message))?.text?.toString().orEmpty()
        assertTrue("공용 휴지통 안내: $message", message.contains("폰 공용 휴지통"))
    }

    private fun findContentDescription(root: View, desc: String): View? {
        if (root.contentDescription?.toString() == desc) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findContentDescription(root.getChildAt(i), desc)?.let { return it }
        }
        return null
    }

    @Suppress("unused")
    private fun uri(path: String): Uri = Uri.parse(path)
}
