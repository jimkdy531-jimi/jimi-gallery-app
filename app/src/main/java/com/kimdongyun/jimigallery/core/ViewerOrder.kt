package com.kimdongyun.jimigallery.core

/**
 * v2.2.6 — 크게 보기(뷰어)의 사진 순서.
 *
 * 그리드에 **보이는 순서**(왼쪽→오른쪽, 위→아래)를 그대로 넘겨받아 그 순서로만 배열한다.
 *
 * v2.2.5 까지는 뷰어가 사진 목록을 통째로 다시 읽어 시간 내림차순으로 늘어놓고, 그 안에서
 * 화면에 있던 사진만 골라 썼다(`all.filter { ids.contains(it.id) }`). 그래서
 * - 이름순·크기순 정렬, 날짜 묶음(월·연도) 화면, 중복·정리 결과 화면처럼 **화면 순서가
 *   시간순과 다른 화면**에서는 옆으로 넘길 때 화면에 보이던 이웃이 아니라 다른 사진이 나왔고,
 * - 촬영 시각이 같은 사진(연사·스크린샷)은 그 안의 순서도 서로 달랐다.
 *
 * 사용자 제보 1("사진을 클릭 후 다음이나 이전 사진으로 넘길 때 순차적으로 넘어가지 않음")이
 * 이것이다. 이제 넘겨받은 id 순서가 곧 뷰어의 순서다.
 */
object ViewerOrder {

    /** 넘겨받은 id 순서대로 사진을 배열한다. 목록에 없는 id 는 건너뛴다. */
    fun arrange(ids: List<Long>, byId: Map<Long, PhotoInfo>): List<PhotoInfo> =
        ids.mapNotNull { byId[it] }

    /** [arrange] 의 배열(LongArray) 판. */
    fun arrange(ids: LongArray, byId: Map<Long, PhotoInfo>): List<PhotoInfo> =
        Array(ids.size) { ids[it] }.asList().let { arrange(it, byId) }

    /** 넘겨받은 순서 기준으로 [photoId] 가 몇 번째인가. 없으면 -1. */
    fun indexOf(ordered: List<PhotoInfo>, photoId: Long): Int =
        if (photoId <= 0) -1 else ordered.indexOfFirst { it.id == photoId }
}
