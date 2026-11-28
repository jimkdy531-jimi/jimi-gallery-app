package com.kimdongyun.jimigallery.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 앱 안 휴지통 한 칸.
 *
 * 안드로이드 10+ 의 저장소 정책(Scoped Storage)에서는 다른 앱이 만든 사진 파일을
 * 사용자 확인 없이 옮기거나 지울 수 없다. 그래서 휴지통은 **파일을 복사해 두지 않고**
 * "지운 사진"으로 표시해 갤러리에서 감추는 방식으로 만든다.
 * - 복원: 표시만 지우면 곧바로 갤러리에 다시 나온다(파일은 그대로라 즉시·안전).
 * - 영구 삭제: MediaStore 삭제 확인창을 사용자가 '허용'해야 실제로 지워진다.
 *
 * 30일이 지나도 파일을 자동으로 지우지 않는다. 만료된 항목은 휴지통에 '만료'로 남겨
 * 사용자가 직접 복원하거나 영구 삭제한다(모르는 사이에 사라지는 일이 없도록).
 */
data class TrashEntry(
    val id: Long,
    val deletedAt: Long,
    val name: String,
    val bucket: String,
    val size: Long,
    val isVideo: Boolean = false
)

object TrashLog {

    /** 휴지통 보관 기간(30일). */
    const val RETENTION_MS: Long = 30L * 24L * 60L * 60L * 1000L

    fun from(photo: PhotoInfo, now: Long): TrashEntry = TrashEntry(
        id = photo.id,
        deletedAt = now,
        name = photo.name,
        bucket = photo.bucket,
        size = photo.size,
        isVideo = photo.isVideo
    )

    /** 저장된 JSON 을 읽는다. 깨진 줄은 버리고 나머지를 살린다. */
    fun parse(json: String?): List<TrashEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<TrashEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optLong("id", -1L)
                if (id <= 0) continue
                out.add(
                    TrashEntry(
                        id = id,
                        deletedAt = o.optLong("deletedAt", 0L),
                        name = o.optString("name", ""),
                        bucket = o.optString("bucket", ""),
                        size = o.optLong("size", 0L),
                        isVideo = o.optBoolean("video", false)
                    )
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun serialize(list: List<TrashEntry>): String {
        val arr = JSONArray()
        for (e in list) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("deletedAt", e.deletedAt)
                    put("name", e.name)
                    put("bucket", e.bucket)
                    put("size", e.size)
                    put("video", e.isVideo)
                }
            )
        }
        return arr.toString()
    }

    /** 새로 지운 사진을 앞에 넣는다. 같은 사진이 이미 있으면 새 기록으로 바꾼다. */
    fun add(existing: List<TrashEntry>, added: List<TrashEntry>): List<TrashEntry> {
        if (added.isEmpty()) return existing
        val ids = added.mapTo(HashSet()) { it.id }
        val kept = existing.filter { it.id !in ids }
        return (added + kept).sortedByDescending { it.deletedAt }
    }

    fun remove(existing: List<TrashEntry>, ids: Collection<Long>): List<TrashEntry> {
        if (ids.isEmpty()) return existing
        val drop = ids.toHashSet()
        return existing.filter { it.id !in drop }
    }

    /** 보관 기간이 지난 항목(자동으로 지우지 않고 '만료'로 보여 준다). */
    fun expired(list: List<TrashEntry>, now: Long): List<TrashEntry> =
        list.filter { now - it.deletedAt >= RETENTION_MS }

    fun isExpired(entry: TrashEntry, now: Long): Boolean = now - entry.deletedAt >= RETENTION_MS

    /** 남은 날(0 이면 오늘 만료). */
    fun daysLeft(entry: TrashEntry, now: Long): Int {
        val left = RETENTION_MS - (now - entry.deletedAt)
        if (left <= 0) return 0
        return ((left + 24L * 60L * 60L * 1000L - 1) / (24L * 60L * 60L * 1000L)).toInt()
    }

    /** 휴지통 안내 줄. */
    fun statusLine(entry: TrashEntry, now: Long): String {
        val days = daysLeft(entry, now)
        return if (days <= 0) "만료됨 · 영구 삭제하거나 복원하세요"
        else "$days 일 뒤 만료 · 복원하면 바로 갤러리로 돌아옵니다"
    }

    fun totalBytes(list: List<TrashEntry>): Long = list.sumOf { it.size }
}
