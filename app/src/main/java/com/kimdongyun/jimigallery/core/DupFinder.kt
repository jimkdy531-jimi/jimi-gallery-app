package com.kimdongyun.jimigallery.core

/** 중복·유사 사진, 스크린샷, 큰 사진 찾기. 순수 계산이라 단위 테스트로 검증한다. */
object DupFinder {

    data class DupGroup(val photos: List<PhotoInfo>, val reason: String) {
        val keeper: PhotoInfo get() = photos.maxByOrNull { it.size } ?: photos.first()
        val removable: List<PhotoInfo> get() = photos.filter { it.id != keeper.id }
        val wastedBytes: Long get() = removable.sumOf { it.size }
    }

    /**
     * 1차: 파일 크기가 같은 것끼리 묶고,
     * 2차: 촬영 시각이 [windowMs] 안쪽이고 해상도가 같으면 같은 사진으로 본다(연사·재저장 대비).
     */
    fun findDuplicates(photos: List<PhotoInfo>, windowMs: Long = 120_000L): List<DupGroup> {
        val bySize = photos.filter { it.size > 0 }.groupBy { it.size }
        val out = ArrayList<DupGroup>()
        for ((_, sameSize) in bySize) {
            if (sameSize.size < 2) continue
            val sorted = sameSize.sortedBy { it.time }
            var cluster = ArrayList<PhotoInfo>()
            cluster.add(sorted.first())
            for (p in sorted.drop(1)) {
                val last = cluster.last()
                val sameRes = p.width == last.width && p.height == last.height
                val near = Math.abs(p.time - last.time) <= windowMs
                if (sameRes && near) {
                    cluster.add(p)
                } else {
                    if (cluster.size > 1) out.add(DupGroup(cluster.toList(), "크기 ${TextUtil.formatBytes(cluster[0].size)} · 같은 해상도"))
                    cluster = arrayListOf(p)
                }
            }
            if (cluster.size > 1) out.add(DupGroup(cluster.toList(), "크기 ${TextUtil.formatBytes(cluster[0].size)} · 같은 해상도"))
        }
        return out.sortedByDescending { it.wastedBytes }
    }

    fun findScreenshots(photos: List<PhotoInfo>): List<PhotoInfo> =
        photos.filter { it.isScreenshot }.sortedByDescending { it.time }

    fun findLarge(photos: List<PhotoInfo>, minBytes: Long = 10L * 1024 * 1024): List<PhotoInfo> =
        photos.filter { it.size >= minBytes }.sortedByDescending { it.size }

    /** 폴더별 용량 요약: (버킷, 장수, 바이트). */
    fun byFolder(photos: List<PhotoInfo>): List<Triple<String, Int, Long>> {
        val m = LinkedHashMap<String, Pair<Int, Long>>()
        for (p in photos) {
            val key = TextUtil.shortFolderPath(p.relPath)
            val cur = m[key] ?: (0 to 0L)
            m[key] = (cur.first + 1) to (cur.second + p.size)
        }
        return m.entries
            .sortedByDescending { it.value.second }
            .map { Triple(it.key, it.value.first, it.value.second) }
    }
}
