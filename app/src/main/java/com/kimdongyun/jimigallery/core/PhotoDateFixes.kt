package com.kimdongyun.jimigallery.core

/**
 * v2.2.6 — **앱이 직접 기억하는 사진 날짜.**
 *
 * ## 왜 앱이 스스로 기억하는가
 * 편집한 사진을 원본 덮어쓰기로 저장하면, 그 파일을 다시 읽은 기기(안드로이드 11+ 의
 * MediaProvider·삼성 갤럭시 FUSE)가 사진 목록의 `DATE_TAKEN`(촬영일)을 비우거나
 * `DATE_MODIFIED`(수정일)를 저장한 시각으로 다시 계산한다. 그래서 사진이 '오늘'로 올라간다.
 *
 * v2.2.4 는 저장 뒤 EXIF 를 고쳐 쓰려 했고, v2.2.5 는 저장 **전**에 만든 바이트에 EXIF 를
 * 박아 그대로 복사했다. 둘 다 기기(MediaProvider)가 값을 어떻게 다시 계산하는지에 기대는
 * 방식이었고, 실기기에서 다시 재발했다.
 *
 * v2.2.6 은 기대를 끊는다. **저장하는 순간 원래 날짜를 앱 안에 적어 두고**(`AppPrefs`),
 * 목록을 만들 때 그 값을 사진의 날짜로 우선 사용한다([PhotoInfo.timeOverride]). 기기가
 * 목록의 날짜를 무엇으로 바꾸든 이 앱의 정렬·날짜 묶음·정보 창은 원래 날짜를 지킨다.
 * EXIF·파일 수정 시각은 그대로 계속 기록하므로 삼성 갤러리·구글 포토도 같은 날짜를 본다.
 *
 * ## 지켜야 할 선
 * - **id 재사용**: 지운 사진의 id 를 폰이 새 사진에 다시 줄 수 있다. 기억할 때 그 줄의
 *   `DATE_ADDED`(초)를 함께 적어 두고, 지금 줄의 값과 다르면 그 기억은 쓰지 않는다.
 * - **쓸모없는 기억은 지운다**: 목록을 다 읽었을 때 없는 id 의 기억은 30일이 지나면 지운다
 *   (SD 카드가 잠깐 빠지는 경우처럼 잠시 안 보이는 사진은 남긴다).
 */
data class DateFix(
    /** 지켜야 할 날짜(ms). */
    val anchorMs: Long,
    /** 그 사진 줄의 `DATE_ADDED`(초). id 재사용을 가려내는 표다. 모르면 0. */
    val addedSec: Long = 0L,
    /** 앱이 이 기억을 적은 시각(ms). 오래된 기억부터 지울 때 쓴다. */
    val savedAtMs: Long = 0L
)

object PhotoDateFixes {

    /** 이만큼만 기억한다. 넘으면 오래된 것부터 지운다(편집은 하루 몇 장 수준). */
    const val MAX_ENTRIES = 500

    /** 목록에서 사라진 사진의 기억을 이만큼은 더 남긴다(30일). */
    const val KEEP_MISSING_MS = 30L * 24 * 60 * 60 * 1000

    private const val ENTRY_SEP = ';'
    private const val FIELD_SEP = ':'

    /**
     * 저장된 문자열 → 기억 표. `id:anchor:added:savedAt` 를 `;` 로 이어 붙인 형식.
     * 깨진 조각은 조용히 건너뛴다(설정이 손상돼도 갤러리는 열려야 한다).
     */
    fun parse(raw: String?): LinkedHashMap<Long, DateFix> {
        val out = LinkedHashMap<Long, DateFix>()
        if (raw.isNullOrBlank()) return out
        for (part in raw.split(ENTRY_SEP)) {
            if (part.isBlank()) continue
            val f = part.split(FIELD_SEP)
            val id = f.getOrNull(0)?.trim()?.toLongOrNull() ?: continue
            val anchor = f.getOrNull(1)?.trim()?.toLongOrNull() ?: continue
            if (id <= 0 || anchor <= 0) continue
            val added = f.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L
            val saved = f.getOrNull(3)?.trim()?.toLongOrNull() ?: 0L
            out[id] = DateFix(anchorMs = anchor, addedSec = added, savedAtMs = saved)
        }
        return out
    }

    /** 기억 표 → 저장 문자열. */
    fun serialize(map: Map<Long, DateFix>): String =
        map.entries.joinToString(ENTRY_SEP.toString()) { (id, f) ->
            "$id$FIELD_SEP${f.anchorMs}$FIELD_SEP${f.addedSec}$FIELD_SEP${f.savedAtMs}"
        }

    /**
     * 한 장의 날짜를 기억한다.
     * @return 적었으면 true(기억은 항상 새 시각으로 다시 적는다).
     */
    fun upsert(
        map: MutableMap<Long, DateFix>,
        id: Long,
        anchorMs: Long,
        addedSec: Long = 0L,
        nowMs: Long
    ): Boolean {
        if (id <= 0 || anchorMs <= 0) return false
        map[id] = DateFix(anchorMs = anchorMs, addedSec = addedSec, savedAtMs = nowMs)
        trim(map, nowMs)
        return true
    }

    /**
     * 쓸모없는 기억을 지운다.
     * @param alive 지금 목록에 있는 사진 id
     * @return 표가 바뀌었으면 true.
     */
    fun prune(map: MutableMap<Long, DateFix>, alive: Set<Long>, nowMs: Long): Boolean {
        val before = map.size
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val (id, fix) = it.next()
            if (alive.contains(id)) continue
            val saved = if (fix.savedAtMs > 0) fix.savedAtMs else nowMs
            if (nowMs - saved > KEEP_MISSING_MS) it.remove()
        }
        trim(map, nowMs)
        return map.size != before
    }

    /** 너무 많이 쌓이면 오래된 것부터 지운다. */
    private fun trim(map: MutableMap<Long, DateFix>, nowMs: Long) {
        if (map.size <= MAX_ENTRIES) return
        val drop = map.size - MAX_ENTRIES
        val oldest = map.entries
            .sortedBy { if (it.value.savedAtMs > 0) it.value.savedAtMs else nowMs }
            .take(drop)
            .map { it.key }
        for (id in oldest) map.remove(id)
    }

    /**
     * 이 사진 줄에 적용할 날짜를 고른다. 기억이 없거나 id 가 다른 사진에 다시 쓰였으면 0.
     * @param addedSec 지금 사진 줄의 `DATE_ADDED`(초). 모르면 0.
     */
    fun anchorFor(map: Map<Long, DateFix>, id: Long, addedSec: Long = 0L): Long {
        val fix = map[id] ?: return 0L
        if (fix.addedSec > 0 && addedSec > 0 && fix.addedSec != addedSec) return 0L
        return fix.anchorMs
    }

    /** 목록의 사진마다 기억한 날짜를 입힌다. 바뀌는 사진만 새 객체로 만든다. */
    fun apply(list: List<PhotoInfo>, map: Map<Long, DateFix>): List<PhotoInfo> {
        if (map.isEmpty() || list.isEmpty()) return list
        var changed = false
        val out = ArrayList<PhotoInfo>(list.size)
        for (p in list) {
            val anchor = anchorFor(map, p.id, p.dateAddedSec)
            if (anchor > 0 && anchor != p.timeOverride) {
                out.add(p.copy(timeOverride = anchor))
                changed = true
            } else {
                out.add(p)
            }
        }
        return if (changed) out else list
    }
}
