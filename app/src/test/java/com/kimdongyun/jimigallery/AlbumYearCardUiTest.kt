package com.kimdongyun.jimigallery

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.kimdongyun.jimigallery.core.PhotoInfo
import org.junit.Assert.assertEquals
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

/**
 * v2.1.0 — 앨범 카드에서 뒤에 있던 연도가 잘리지 않고 앞(배지)에 보이는지.
 * 사용자 신고: "가족·생활 이름이 너무 길어서 연도가 뒤에 안 보인다".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AlbumYearCardUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun content(activity: MainActivity): View = activity.findViewById(R.id.content)

    private fun title(activity: MainActivity): String =
        activity.findViewById<TextView>(R.id.appTitle).text.toString()

    private fun photo(id: Long, bucket: String, time: Long): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = "IMG_$id.jpg",
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 2048L,
        width = 100,
        height = 100,
        bucket = bucket,
        relPath = "DCIM/$bucket/"
    )

    private fun inject(activity: MainActivity, list: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(activity, list)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(activity)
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

    private fun albumCards(a: MainActivity): List<View> {
        val grid = a.findViewById<LinearLayout>(R.id.albumGrid) ?: return emptyList()
        val out = ArrayList<View>()
        for (r in 0 until grid.childCount) {
            val row = grid.getChildAt(r) as? LinearLayout ?: continue
            for (c in 0 until row.childCount) {
                val card = row.getChildAt(c)
                if (card.layoutParams is LinearLayout.LayoutParams &&
                    (card.layoutParams as LinearLayout.LayoutParams).width > 0
                ) {
                    out.add(card)
                }
            }
        }
        return out
    }

    @Test
    fun yearAtTheEndShowsAsBadgeInFront() {
        val a = open()
        inject(
            a,
            listOf(
                photo(1, "05 가족·생활 2016-2017", 3_000L),
                photo(2, "05 가족·생활 2016-2017", 2_000L),
                photo(3, "2025 가족·생활", 1_000L)
            )
        )
        a.findViewById<TextView>(R.id.tab1).performClick()

        val all = texts(content(a))
        assertTrue("연도 배지가 보여야 합니다: $all", all.contains("2016-2017"))
        assertTrue("연도 배지(앞에 온 연도): $all", all.contains("2025"))
        assertTrue("이름은 연도를 뺀 채 보여야 합니다: $all", all.contains("05 가족·생활"))
        assertTrue("이름만 남은 카드: $all", all.contains("가족·생활"))

        val cards = albumCards(a)
        val card = cards.firstOrNull { it.contentDescription?.contains("2016-2017") == true }
        assertNotNull("연도가 붙은 앨범 카드: ${cards.map { it.contentDescription }}", card)
    }

    /** 앨범을 열면 제목에도 연도가 앞에 온다. */
    @Test
    fun albumDetailHeaderShowsYearFirst() {
        val a = open()
        inject(a, listOf(photo(1, "05 가족·생활 2016-2017", 1_000L)))
        a.findViewById<TextView>(R.id.tab1).performClick()
        val grid = a.findViewById<LinearLayout>(R.id.albumGrid)!!
        // v2.2.0 — 주요 앨범 맨 앞은 스마트 앨범이므로 연도가 붙은 폴더 카드를 찾아 누른다.
        val cards = albumCards(a).filter { it.contentDescription?.contains("2016-2017") == true }
        assertTrue("연도 앨범 카드: ${albumCards(a).map { it.contentDescription }}", cards.isNotEmpty())
        cards.first().performClick()
        assertEquals("2016-2017 · 05 가족·생활", title(a))
    }

    /** 연도가 없는 폴더는 그대로. */
    @Test
    fun folderWithoutYearIsUnchanged() {
        val a = open()
        inject(a, listOf(photo(1, "카메라", 1_000L)))
        a.findViewById<TextView>(R.id.tab1).performClick()
        assertTrue(texts(content(a)).contains("카메라"))
    }
}
