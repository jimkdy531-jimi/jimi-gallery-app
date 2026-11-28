package com.kimdongyun.jimigallery.core

/**
 * SD 카드로 정리안을 적용할 때 '이미 있는 파일'과 겹치는지 판단한다.
 *
 * 배경: 4,683장짜리 정리안을 적용하다 앱이 백그라운드에서 중단되면 일부 폴더에는
 * 파일이 이미 복사돼 있다. 예전 코드는 다시 적용할 때 무조건 `(2)` 를 붙여
 * 같은 사진을 두 벌로 만들어 SD 카드를 두 배로 채웠다.
 *
 * 규칙(안전한 쪽으로):
 * - 대상 폴더에 **같은 파일명 + 같은 크기**의 파일이 있으면 이미 복사된 것으로 보고 건너뛴다.
 * - 이름은 같은데 크기가 다르면 덮어쓰지 않고 `(2)` 처럼 새 이름으로 복사한다.
 *   (원본을 잃지 않으려는 것. 중단되며 잘린 파일은 [isPartialCopy] 로 판단해 따로 정리한다)
 */
object CopyDedupe {

    /** 한 장의 복사 판단 결과. */
    data class Decision(val skip: Boolean, val finalName: String) {
        val willCopy: Boolean get() = !skip
    }

    /**
     * @param baseName 정리된 원래 파일 이름(예: `IMG_20260412_103355.jpg`)
     * @param photoSize 원본 사진 크기(바이트). 0 이면 크기를 믿을 수 없어 비교하지 않는다.
     * @param existing 대상 폴더에 이미 있는 파일 이름 → 크기
     */
    fun decide(baseName: String, photoSize: Long, existing: Map<String, Long>): Decision {
        val sameSize = existing[baseName]
        if (sameSize != null && isSameFile(sameSize, photoSize)) {
            return Decision(skip = true, finalName = baseName)
        }
        return Decision(skip = false, finalName = TextUtil.uniqueName(baseName, existing.keys))
    }

    /** 이름이 같을 때 '같은 파일'로 볼 수 있는지(양쪽 크기를 알 때만 참). */
    fun isSameFile(existingSize: Long, photoSize: Long): Boolean =
        photoSize > 0 && existingSize > 0 && existingSize == photoSize

    /** 이름이 같은데 크기가 작으면 중단되며 잘린 '반쯤 복사된' 파일로 본다. */
    fun isPartialCopy(existingSize: Long, photoSize: Long): Boolean =
        photoSize > 0 && existingSize in 1 until photoSize

    /**
     * `IMG_0001 (2).jpg` → `IMG_0001.jpg` 와 2. 접미사가 없으면 null.
     * 예전 실행이 남긴 중복 사본을 찾는 데 쓴다.
     */
    fun splitCopySuffix(name: String): Pair<String, Int>? {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        val m = Regex("^(.*) \\((\\d+)\\)$").find(base) ?: return null
        val root = m.groupValues[1]
        val n = m.groupValues[2].toIntOrNull() ?: return null
        if (root.isBlank()) return null
        return (root + ext) to n
    }

    /**
     * 같은 사진이 여러 이름으로 저장돼 있을 때 지워도 되는 사본 이름들.
     * (예: `IMG_0001.jpg` 와 `IMG_0001 (2).jpg` 가 같은 크기 → `IMG_0001 (2).jpg` 를 지운다)
     *
     * 안전 규칙:
     * - 같은 뿌리 이름을 가진 파일이 2개 이상이고 **모두 크기가 같을 때만** 중복으로 본다.
     * - 접미사 없는 원본 이름을 남기고, 없으면 가장 작은 번호를 남긴다.
     */
    fun duplicateVictims(names: Collection<String>, sizeOf: (String) -> Long): List<String> {
        val groups = LinkedHashMap<String, MutableList<Pair<String, Int>>>()
        for (name in names) {
            val (root, n) = splitCopySuffix(name) ?: continue
            groups.getOrPut(root) { ArrayList() }.add(name to n)
        }
        val victims = ArrayList<String>()
        for ((root, copies) in groups) {
            val all = ArrayList<String>()
            if (root in names) all.add(root)
            all.addAll(copies.map { it.first })
            if (all.size < 2) continue
            val sizes = all.map { sizeOf(it) }
            if (sizes.any { it <= 0 }) continue
            if (sizes.toSet().size != 1) continue
            // 남길 하나: 접미사 없는 이름이 있으면 그것, 없으면 번호가 가장 작은 것
            val keep = if (root in names) root
            else copies.minByOrNull { it.second }?.first ?: continue
            victims.addAll(all.filter { it != keep })
        }
        return victims
    }
}
