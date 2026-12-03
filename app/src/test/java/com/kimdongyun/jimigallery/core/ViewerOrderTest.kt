package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.2.6 — 사용자 제보 1("사진을 클릭 후 다음이나 이전 사진으로 넘길 때 순차적으로 넘어가지 않음").
 *
 * 그리드에 보이는 순서를 그대로 넘겼는데 뷰어가 사진을 다시 시간순으로 정렬해 버리면,
 * 화면에 보이던 옆 사진이 아니라 전혀 다른 사진이 나온다. [ViewerOrder] 는 넘겨받은 순서를
 * 그대로 지킨다.
 */
class ViewerOrderTest {

    private fun photo(id: Long, taken: Long = 1_700_000_000_000L - id * 1_000L) = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = "IMG_$id.jpg",
        mime = "image/jpeg",
        takenAt = taken,
        modifiedAt = taken,
        size = 1_000L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/"
    )

    private val byId: Map<Long, PhotoInfo> = listOf(photo(1), photo(2), photo(3), photo(4))
        .associateBy { it.id }

    @Test
    fun `넘겨받은 순서를 시간순으로 다시 정렬하지 않는다`() {
        // 화면 순서: 2 → 4 → 1 → 3 (이름순·크기순·날짜 묶음 화면에서는 시간순과 다르다)
        val ordered = ViewerOrder.arrange(listOf(2L, 4L, 1L, 3L), byId)
        assertEquals(listOf(2L, 4L, 1L, 3L), ordered.map { it.id })
    }

    @Test
    fun `목록에 없는 id 는 건너뛰고 나머지 순서는 지킨다`() {
        val ordered = ViewerOrder.arrange(listOf(3L, 99L, 1L), byId)
        assertEquals(listOf(3L, 1L), ordered.map { it.id })
    }

    @Test
    fun `LongArray 로 넘겨도 같은 순서다`() {
        val ordered = ViewerOrder.arrange(longArrayOf(4L, 2L, 3L, 1L), byId)
        assertEquals(listOf(4L, 2L, 3L, 1L), ordered.map { it.id })
    }

    @Test
    fun `indexOf 는 넘겨받은 순서에서의 자리를 돌려준다`() {
        val ordered = ViewerOrder.arrange(listOf(2L, 4L, 1L, 3L), byId)
        assertEquals(0, ViewerOrder.indexOf(ordered, 2L))
        assertEquals(3, ViewerOrder.indexOf(ordered, 3L))
        assertEquals(-1, ViewerOrder.indexOf(ordered, 99L))
        assertEquals(-1, ViewerOrder.indexOf(ordered, -1L))
    }

    @Test
    fun `넘겨받은 순서로 이웃 사진이 정해진다`() {
        // 4번 사진을 열었다면 다음 사진은 시간상 앞선 1번이 아니라 화면에서 옆에 있던 1번이다.
        val ordered = ViewerOrder.arrange(listOf(2L, 4L, 1L, 3L), byId)
        val at = ViewerOrder.indexOf(ordered, 4L)
        assertEquals(1, at)
        assertEquals(1L, ordered[at + 1].id)
        assertTrue("옛 방식(시간순)이었다면 3번이 나왔을 자리다", ordered[at + 1].id != 3L)
    }
}
