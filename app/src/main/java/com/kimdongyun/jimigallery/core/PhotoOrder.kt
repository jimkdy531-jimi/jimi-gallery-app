package com.kimdongyun.jimigallery.core

/**
 * 사진 정렬 기준 — v2.2.0.
 *
 * 삼성 갤러리의 `정렬` 메뉴(최신순·오래된순·이름순·크기순)와 같은 뜻이다.
 * 목록 자체를 정렬하고, 날짜 묶음(일·월·연도) 안에서도 같은 순서를 쓴다.
 */
enum class PhotoOrder(val label: String) {

    NEWEST("최신순"),
    OLDEST("오래된순"),
    NAME("이름순"),
    SIZE("크기순");

    /** 사진 목록을 이 순서로 정렬한다(같은 값이면 이름으로 안정 정렬). */
    fun apply(list: List<PhotoInfo>): List<PhotoInfo> = when (this) {
        NEWEST -> list.sortedWith(
            compareByDescending<PhotoInfo> { it.time }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
        OLDEST -> list.sortedWith(
            compareBy<PhotoInfo> { it.time }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
        NAME -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        SIZE -> list.sortedWith(
            compareByDescending<PhotoInfo> { it.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
    }

    /** 날짜 묶음의 순서 — 최신순이면 최근 묶음이 위, 오래된순이면 아래부터. */
    fun groupAscending(): Boolean = this == OLDEST

    fun next(): PhotoOrder = values()[(ordinal + 1) % values().size]

    companion object {
        fun of(name: String?): PhotoOrder =
            values().firstOrNull { it.name.equals(name, true) } ?: NEWEST
    }
}

/** 앨범 카드 정렬 기준. */
enum class AlbumOrder(val label: String) {
    RECENT("최근순"),
    NAME("이름순"),
    COUNT("사진 많은 순");

    fun next(): AlbumOrder = values()[(ordinal + 1) % values().size]

    companion object {
        fun of(name: String?): AlbumOrder =
            values().firstOrNull { it.name.equals(name, true) } ?: RECENT
    }
}
