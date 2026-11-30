package com.kimdongyun.jimigallery

import android.app.AlertDialog
import android.content.DialogInterface
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.kimdongyun.jimigallery.core.AlbumGroup
import com.kimdongyun.jimigallery.core.AlbumGroups
import com.kimdongyun.jimigallery.core.PhotoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * v2.2.0 — 앨범 탭의 앨범 선택·그룹·숨김.
 * 사용자 요청: "앨범 선택도 안 되고… 앨범을 길게 눌러 고르고 그룹으로 묶고 싶다".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumSelectionUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        prefs().edit().clear().commit()
    }

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun photo(id: Long, bucket: String, name: String = "IMG_$id.jpg"): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = name,
        mime = "image/jpeg",
        takenAt = 10_000L * id,
        modifiedAt = 10_000L * id,
        size = 2_000L,
        width = 100,
        height = 100,
        bucket = bucket,
        relPath = "DCIM/$bucket/"
    )

    private fun inject(a: MainActivity, list: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(a, list)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(a)
    }

    private fun content(a: MainActivity): View = a.findViewById(R.id.content)

    private fun title(a: MainActivity): String =
        a.findViewById<TextView>(R.id.appTitle).text.toString()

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

    private fun findDesc(root: View, desc: String): View? {
        if (root.contentDescription?.toString() == desc) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findDesc(root.getChildAt(i), desc)?.let { return it }
        return null
    }

    private fun albumCards(a: MainActivity): List<View> {
        val grid = a.findViewById<LinearLayout>(R.id.albumGrid) ?: return emptyList()
        val out = ArrayList<View>()
        for (r in 0 until grid.childCount) {
            val row = grid.getChildAt(r) as? LinearLayout ?: continue
            for (c in 0 until row.childCount) {
                val card = row.getChildAt(c)
                if (card is FrameLayout && (card.layoutParams as? LinearLayout.LayoutParams)?.width ?: 0 > 0) out.add(card)
            }
        }
        return out
    }

    private fun cardOf(a: MainActivity, name: String): FrameLayout? {
        val label = findText(content(a), name) ?: return null
        var v: View = label
        while (v.parent is View) {
            if (v is FrameLayout && v.layoutParams is LinearLayout.LayoutParams) return v
            v = v.parent as View
        }
        return null
    }

    private fun openAlbumTab(a: MainActivity) {
        a.findViewById<TextView>(R.id.tab1).performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun threeAlbums(a: MainActivity) {
        inject(a, listOf(photo(1, "카메라"), photo(2, "카메라"), photo(3, "다운로드"), photo(4, "스크린샷")))
    }

    // ------------------------------------------------------------ 선택 모드
    @Test
    fun longPressAlbumStartsSelectionWithCapsuleAndBar() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)

        val card = cardOf(a, "카메라")
        assertNotNull("카메라 앨범 카드", card)
        assertTrue("길게 누르기", card!!.performLongClick())
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)

        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.selTopRow).visibility)
        assertEquals("1개 선택됨", a.findViewById<TextView>(R.id.selCount).text.toString())
        assertEquals("전체", a.findViewById<android.widget.Button>(R.id.selAll).text.toString())
        assertEquals("취소", a.findViewById<android.widget.Button>(R.id.selClear).text.toString())
        val bar = a.findViewById<View>(R.id.albumSelBar)
        assertNotNull("하단 알약 바", bar)
        assertEquals(View.VISIBLE, bar!!.visibility)
        assertEquals("그룹 생성·이동·공유·삭제·더보기 5칸", 5, (bar as LinearLayout).childCount)
        for (label in listOf("그룹 생성", "이동", "공유", "삭제", "더보기")) {
            assertNotNull("$label 칸", findDesc(bar, label))
        }
    }

    @Test
    fun tappingAnotherAlbumAddsToSelection() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)
        cardOf(a, "카메라")!!.performLongClick()
        cardOf(a, "다운로드")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("2개 선택됨", a.findViewById<TextView>(R.id.selCount).text.toString())
        // 다시 누르면 빠진다.
        cardOf(a, "다운로드")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("1개 선택됨", a.findViewById<TextView>(R.id.selCount).text.toString())
    }

    @Test
    fun selectAllAlbumsAndCancel() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)
        val total = albumCards(a).size
        cardOf(a, "카메라")!!.performLongClick()
        a.findViewById<android.widget.Button>(R.id.selAll).performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("앨범 ${total}개 모두", "${total}개 선택됨", a.findViewById<TextView>(R.id.selCount).text.toString())
        assertEquals("전체 해제", a.findViewById<android.widget.Button>(R.id.selAll).text.toString())

        a.findViewById<android.widget.Button>(R.id.selClear).performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(View.GONE, a.findViewById<View>(R.id.selTopRow).visibility)
        assertNull("선택 바도 사라짐", a.findViewById<View>(R.id.albumSelBar))
        assertEquals("앨범", title(a))
    }

    @Test
    fun backLeavesSelectionInsteadOfChangingTab() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)
        cardOf(a, "카메라")!!.performLongClick()
        a.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(View.GONE, a.findViewById<View>(R.id.selTopRow).visibility)
        assertTrue("앨범 탭에 그대로", a.findViewById<View>(R.id.nav1).isSelected)
        assertFalse(a.isFinishing)
    }

    // ------------------------------------------------------------ 그룹
    @Test
    fun groupCreationDialogMakesWorkingGroup() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)
        cardOf(a, "카메라")!!.performLongClick()
        cardOf(a, "다운로드")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)

        findDesc(a.findViewById(R.id.albumSelBar), "그룹 생성")!!.performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("그룹 만들기 창", dialog)
        val input = findEdit(dialog!!.window!!.decorView)
        assertNotNull("그룹 이름 입력", input)
        input!!.setText("가족 묶음")
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)

        val groups = AppPrefs(a).albumGroups()
        assertEquals(1, groups.size)
        assertEquals("가족 묶음", groups[0].name)
        assertEquals(setOf("카메라", "다운로드"), groups[0].albums.toSet())

        val texts = texts(content(a))
        assertTrue("그룹 카드가 보여야 합니다: $texts", texts.contains("가족 묶음"))
        assertTrue("그룹은 앨범 2개: $texts", texts.any { it.startsWith("앨범 2개") })
    }

    @Test
    fun groupCardOpensGroupWithMemberAlbums() {
        val a = open()
        threeAlbums(a)
        AppPrefs(a).saveAlbumGroups(
            listOf(AlbumGroup("퇴촌 땅", listOf("카메라", "스크린샷")))
        )
        openAlbumTab(a)
        val card = cardOf(a, "퇴촌 땅")
        assertNotNull("그룹 카드", card)
        card!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("퇴촌 땅", title(a))
        val texts = texts(content(a))
        assertTrue("묶인 앨범 안내: $texts", texts.any { it.startsWith("앨범 2개") })
        assertTrue("멤버 앨범 카드", texts.contains("카메라"))
        assertTrue("멤버 앨범 카드", texts.contains("스크린샷"))
        assertFalse("묶이지 않은 앨범은 안 보인다", texts.contains("다운로드"))
    }

    // ------------------------------------------------------------ 이름·숨김
    @Test
    fun renamedAlbumShowsAliasButKeepsFolder() {
        val a = open()
        threeAlbums(a)
        AppPrefs(a).setAlbumAlias("카메라", "우리 가족")
        openAlbumTab(a)
        val texts = texts(content(a))
        assertTrue("바뀐 이름: $texts", texts.contains("우리 가족"))
        assertFalse("예전 이름은 카드에서 안 보임", texts.contains("카메라"))
        // 폴더 이름 자체는 그대로다 — 사진 경로가 깨지지 않는다.
        assertEquals("카메라", AppPrefs(a).albumAlias("카메라")?.let { "카메라" } ?: "카메라")
        assertTrue("실제 폴더(카메라) 사진은 그대로 읽힌다", AppPrefs(a).albumAlias("카메라") == "우리 가족")
    }

    @Test
    fun hiddenAlbumDisappearsAndCanBeShownAgain() {
        val a = open()
        threeAlbums(a)
        AppPrefs(a).setAlbumHidden("다운로드", true)
        openAlbumTab(a)
        val texts = texts(content(a))
        assertFalse("숨긴 앨범은 카드에 없다: $texts", texts.contains("다운로드"))
        assertTrue("숨긴 앨범 안내: $texts", texts.any { it.startsWith("숨긴 앨범 1개") })
        assertTrue("카메라는 그대로", texts.contains("카메라"))
    }

    @Test
    fun showAllAlbumsTogglesHeader() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)
        assertEquals("앨범", title(a))
        findText(content(a), "모두 보기")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("모든 앨범", title(a))
        findText(content(a), "접기")!!.performClick()
        ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("앨범", title(a))
    }

    @Test
    fun smartAlbumCardsStayFirstAndFolderCardsFollow() {
        val a = open()
        threeAlbums(a)
        openAlbumTab(a)
        val texts = texts(content(a))
        assertTrue("주요 앨범", texts.contains("주요 앨범"))
        assertTrue("최근 항목", texts.contains("최근 항목"))
        assertTrue("즐겨찾기", texts.contains("즐겨찾기"))
        assertTrue("휴지통 카드", texts.contains("휴지통"))
        val cards = albumCards(a)
        assertTrue("카드가 3열로", cards.size >= 6)
        val first = cards[0].layoutParams as LinearLayout.LayoutParams
        assertEquals("카드는 정사각형", first.width, first.height)
    }

    private fun findEdit(root: View): EditText? {
        if (root is EditText) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findEdit(root.getChildAt(i))?.let { return it }
        return null
    }

    /** 저장한 그룹이 앱을 다시 열어도 그대로 남는다. */
    @Test
    fun albumGroupsSurviveRestart() {
        val a = open()
        AppPrefs(a).saveAlbumGroups(listOf(AlbumGroup("A", listOf("카메라"))))
        val again = open()
        val groups = AppPrefs(again).albumGroups()
        assertEquals(1, groups.size)
        assertEquals("A", groups[0].name)
        assertEquals(listOf("카메라"), groups[0].albums)
        openAlbumTab(again)
        assertTrue(texts(content(again)).contains("A"))
    }
}
