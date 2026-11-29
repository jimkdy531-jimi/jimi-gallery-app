package com.kimdongyun.jimigallery.core

/**
 * 앨범(폴더) 이름에서 연도를 찾아 앞세운다. v2.1.0
 *
 * 지미가 만든 폴더 이름은 `가족·생활 2016-2017`, `05 가족·생활 2025` 처럼 연도가 뒤에 붙는다.
 * 카드에서는 이름이 길어 뒤쪽 연도가 잘렸기 때문에(사용자 피드백), 연도를 뽑아 배지·제목 앞에
 * 보여 주고 나머지 이름만 카드에 그린다. 실제 폴더 이름은 바꾸지 않는다.
 *
 * 예)
 *  - `05 가족·생활 2016-2017` → year `2016-2017`, name `05 가족·생활`
 *  - `2025 가족·생활`          → year `2025`,      name `가족·생활`
 *  - `부동산·토지 2019~2026`   → year `2019-2026`, name `부동산·토지`
 *  - `카메라`                  → year null,        name `카메라`
 */
data class AlbumTitle(
    /** 화면에 보여 줄 연도 표기. 없으면 null. 예: `2025`, `2016-2017`, `2016·2025` */
    val year: String?,
    /** 연도를 뺀 나머지 이름. 예: `05 가족·생활` */
    val name: String,
    /** 원래 폴더 이름(정보 화면·검색에 쓴다). */
    val full: String
) {
    /** 카드 제목으로 쓸 한 줄. 연도가 있으면 맨 앞에 둔다. */
    val display: String
        get() = when {
            year == null -> name
            name.isBlank() -> year
            else -> "$year · $name"
        }

    companion object {
        /** `2016-2017`, `2016~2017`, `2016년–2017년` 같은 두 해 범위. */
        private val RANGE = Regex(
            """(?<!\d)((?:19|20)\d{2})\s*년?\s*[-~–—]\s*((?:19|20)\d{2})\s*년?(?!\d)"""
        )

        /** `2025`, `2025년` 같은 한 해. */
        private val SINGLE = Regex("""(?<!\d)((?:19|20)\d{2})\s*년?(?!\d)""")

        /** 연도를 걷어낸 자리에 남는 껍데기(구분자·빈 괄호). */
        private val EDGE_JUNK = charArrayOf(
            ' ', '\t', '·', '-', '–', '—', '~', '_', ',', '.', '|', '/', ':', '(', ')', '[', ']', '{', '}', '+', '&', '\''
        )

        fun parse(raw: String): AlbumTitle {
            val full = raw.trim()
            if (full.isEmpty()) return AlbumTitle(null, "", full)

            val labels = ArrayList<String>()
            val spans = ArrayList<IntRange>()

            for (m in RANGE.findAll(full)) {
                val a = m.groupValues[1]
                val b = m.groupValues[2]
                val label = if (a == b) a else "$a-$b"
                if (!labels.contains(label)) labels.add(label)
                spans.add(m.range)
            }
            for (m in SINGLE.findAll(full)) {
                if (spans.any { m.range.first >= it.first && m.range.last <= it.last }) continue
                val y = m.groupValues[1]
                if (labels.none { it.split('-').contains(y) }) labels.add(y)
                spans.add(m.range)
            }

            var rest = full
            for (r in spans.sortedByDescending { it.first }) {
                rest = rest.removeRange(r.first, r.last + 1)
            }
            rest = rest.replace(Regex("""\(\s*\)|\[\s*\]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            // 연도만 걷어낸 자리에 남은 구분자 조각("·", "-", "(" …)은 버린다.
            rest = rest.split(' ')
                .filter { token -> token.isNotEmpty() && token.any { !EDGE_JUNK.contains(it) } }
                .joinToString(" ")
                .trim { c -> EDGE_JUNK.contains(c) }
                .replace(Regex("""\s+"""), " ")
                .trim()

            val year = if (labels.isEmpty()) null else labels.joinToString("·")
            return AlbumTitle(year, rest, full)
        }
    }
}
