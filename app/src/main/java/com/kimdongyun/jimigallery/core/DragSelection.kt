package com.kimdongyun.jimigallery.core

/**
 * v1.0.6 드래그 범위 선택 계산기.
 *
 * 그리드에 보이는 순서(`ids`, 왼쪽→오른쪽·위→아래)를 기준으로
 * 손가락이 지나간 구간(시작 번호~지금 번호)의 사진을 한꺼번에 더하거나 뺀다.
 *
 * - 이미 선택되지 않은 사진에서 시작하면 그 구간을 **선택**한다.
 * - 이미 선택된 사진에서 시작하면 그 구간을 **해제**한다(삼성 갤러리와 같은 방식).
 *
 * 화면(안드로이드 View)과 상관없는 순수 계산이라 단위 테스트로 범위를 확인한다.
 */
class DragRangeSelection(private val ids: List<Long>) {

    /** 손가락을 댄 사진의 그리드 번호. -1 이면 아직 시작하지 않았다. */
    private var anchor = -1

    /** 드래그를 시작할 때의 선택 상태(범위 밖 사진은 이대로 남는다). */
    private var base: Set<Long> = emptySet()

    /** true 면 범위를 더한다(선택), false 면 뺀다(해제). */
    private var addMode = true

    val started: Boolean get() = anchor >= 0

    val adding: Boolean get() = addMode

    /** 시작 사진의 그리드 번호(화면 밖으로 나갔을 때 되돌릴 기준). */
    val anchorIndex: Int get() = anchor

    /**
     * 드래그 선택을 시작한다.
     * @param index 손가락을 댄 사진의 그리드 번호
     * @param selected 지금까지의 선택(다른 곳에서 골라 둔 사진 포함)
     * @return 시작 사진 한 장이 반영된 선택 상태
     */
    fun begin(index: Int, selected: Set<Long>): LinkedHashSet<Long> {
        base = LinkedHashSet(selected)
        if (ids.isEmpty()) {
            anchor = -1
            return LinkedHashSet(base)
        }
        anchor = index.coerceIn(0, ids.lastIndex)
        // 시작 사진이 이미 선택돼 있으면 '범위 해제', 아니면 '범위 선택'.
        addMode = !base.contains(ids[anchor])
        return applyTo(anchor)
    }

    /**
     * 지금 손가락이 가리키는 사진까지의 범위를 반영한 선택 상태를 돌려준다.
     * 시작 전이면 [begin] 전의 선택을 그대로 돌려준다.
     */
    fun applyTo(index: Int): LinkedHashSet<Long> {
        val out = LinkedHashSet(base)
        if (anchor < 0 || ids.isEmpty()) return out
        val i = index.coerceIn(0, ids.lastIndex)
        val from = minOf(anchor, i)
        val to = maxOf(anchor, i)
        for (k in from..to) {
            if (addMode) out.add(ids[k]) else out.remove(ids[k])
        }
        return out
    }

    /** 손가락을 떼었다. 다음 드래그는 새로 시작한다. */
    fun end() {
        anchor = -1
        base = emptySet()
    }
}
