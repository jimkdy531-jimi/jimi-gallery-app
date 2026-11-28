package com.kimdongyun.jimigallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 복사가 끝난 뒤 남는 '원본 정리 대기열'이 앱을 다시 열어도 남아 있는지,
 * 확인창에서 지운 만큼만 줄어드는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JimiJobStorePendingDeleteTest {

    @Test
    fun pendingDeleteQueueSurvivesRestartAndShrinksAsDeleted() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = JimiJobStore(ctx)
        store.clearPendingDelete()
        assertTrue(store.pendingDeleteIds().isEmpty())

        store.savePendingDeleteIds(listOf(101L, 102L, 103L))
        // 앱이 다시 만들어져도 남아 있어야 한다.
        assertEquals(listOf(101L, 102L, 103L), JimiJobStore(ctx).pendingDeleteIds())

        store.removePendingDeleteIds(listOf(101L))
        assertEquals(listOf(102L, 103L), JimiJobStore(ctx).pendingDeleteIds())

        store.clearPendingDelete()
        assertTrue(JimiJobStore(ctx).pendingDeleteIds().isEmpty())
    }

    @Test
    fun clearingJobKeepsPendingDeleteQueue() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = JimiJobStore(ctx)
        store.savePendingDeleteIds(listOf(7L, 8L))
        store.clear() // '서버 썸네일 지우기' 등으로 작업 기록을 지워도
        // SD 카드로 정리된 원본은 여전히 정리해야 한다.
        assertEquals(listOf(7L, 8L), JimiJobStore(ctx).pendingDeleteIds())
        store.clearPendingDelete()
    }
}
