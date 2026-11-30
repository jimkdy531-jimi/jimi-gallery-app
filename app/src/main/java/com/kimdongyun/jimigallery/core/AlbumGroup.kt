package com.kimdongyun.jimigallery.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 앨범 그룹(폴더 묶음) — v2.2.0.
 *
 * 삼성 갤러리의 앨범 그룹처럼 여러 앨범을 하나의 큰 묶음으로 묶는다.
 * 한 앨범은 한 그룹에만 들어간다(같은 앨범이 두 그룹에 겹치지 않는다).
 * 묶기는 표시만 바꾸고 **폰의 폴더·파일은 건드리지 않는다.**
 */
data class AlbumGroup(
    val name: String,
    /** 묶인 앨범(폴더) 이름들 — Album.title 과 같은 문자열. */
    val albums: List<String>
) {
    val size: Int get() = albums.size
}

object AlbumGroups {

    /** 그룹 이름 길이 상한. */
    const val MAX_NAME = 40

    /** 묶인 앨범의 대표 이름(그룹 카드 부제). */
    fun summary(group: AlbumGroup, max: Int = 2): String {
        if (group.albums.isEmpty()) return "앨범 없음"
        val head = group.albums.take(max).joinToString(", ") { AlbumTitle.parse(it).name.ifBlank { it } }
        return if (group.albums.size > max) "$head 외 ${group.albums.size - max}개" else head
    }

    /** 그룹 이름을 다듬는다(앞뒤 공백 제거·빈 이름 막기·길이 제한). */
    fun cleanName(raw: String, fallback: String = "새 그룹"): String {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) return fallback
        return trimmed.take(MAX_NAME)
    }

    /** 같은 이름 그룹이 이미 있는가. */
    fun hasName(list: List<AlbumGroup>, name: String): Boolean =
        list.any { it.name.equals(name.trim(), ignoreCase = true) }

    /** 이름이 겹치지 않게 뒤에 번호를 붙인다. */
    fun uniqueName(list: List<AlbumGroup>, base: String): String {
        val clean = cleanName(base)
        if (!hasName(list, clean)) return clean
        var n = 2
        while (hasName(list, "$clean $n")) n++
        return "$clean $n"
    }

    /**
     * 그룹을 새로 만든다. 이미 다른 그룹에 있던 앨범은 그 그룹에서 빼고 새 그룹으로 옮긴다.
     * (묶이지 않은 앨범만으로는 그룹을 만들지 않는다 — 빈 그룹은 남기지 않는다.)
     */
    fun create(list: List<AlbumGroup>, name: String, albums: Collection<String>): List<AlbumGroup> {
        val cleaned = albums.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return list
        // 같은 이름의 그룹이 이미 있으면 새로 만들지 않고 그 그룹에 넣는다.
        if (hasName(list, cleanName(name))) return addTo(list, name, cleaned)
        val groupName = cleanName(name)
        val rest = detach(list, cleaned)
        return rest + AlbumGroup(groupName, cleaned)
    }

    /** 여러 그룹에 있던 앨범을 모두 빼고 남은 그룹만 돌려준다(빈 그룹은 없앤다). */
    fun detach(list: List<AlbumGroup>, albums: Collection<String>): List<AlbumGroup> {
        if (albums.isEmpty()) return list
        val drop = albums.map { it.trim() }.toHashSet()
        return list.mapNotNull { g ->
            val left = g.albums.filter { it !in drop }
            when {
                left.isEmpty() -> null
                left.size == g.albums.size -> g
                else -> g.copy(albums = left)
            }
        }
    }

    /** 앨범을 그룹에 넣는다(없는 그룹이면 만든다). 이미 다른 그룹에 있으면 옮긴다. */
    fun addTo(list: List<AlbumGroup>, groupName: String, albums: Collection<String>): List<AlbumGroup> {
        val cleaned = albums.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return list
        val existing = list.firstOrNull { it.name.equals(groupName.trim(), ignoreCase = true) }
        val rest = detach(list, cleaned)
        return if (existing == null) {
            rest + AlbumGroup(cleanName(groupName), cleaned)
        } else {
            val merged = (existing.albums + cleaned).distinct()
            rest.map { if (it.name == existing.name) it.copy(albums = merged) else it }
                .ifEmpty { listOf(AlbumGroup(existing.name, merged)) }
        }
    }

    /** 앨범을 그룹에서 뺀다. */
    fun removeFrom(list: List<AlbumGroup>, groupName: String, albums: Collection<String>): List<AlbumGroup> {
        val target = list.firstOrNull { it.name == groupName } ?: return list
        val drop = albums.toHashSet()
        val left = target.albums.filter { it !in drop }
        return if (left.isEmpty()) list.filter { it.name != groupName }
        else list.map { if (it.name == groupName) it.copy(albums = left) else it }
    }

    fun rename(list: List<AlbumGroup>, from: String, to: String): List<AlbumGroup> {
        val target = list.firstOrNull { it.name == from } ?: return list
        val name = uniqueName(list.filter { it.name != from }, to)
        return list.map { if (it.name == from) target.copy(name = name) else it }
    }

    /** 그룹 자체를 푼다(앨범은 그대로 남는다). */
    fun remove(list: List<AlbumGroup>, name: String): List<AlbumGroup> =
        list.filter { it.name != name }

    /** 앨범이 사라졌을 때(삭제·숨김) 그룹에서도 정리한다. */
    fun prune(list: List<AlbumGroup>, aliveAlbums: Collection<String>): List<AlbumGroup> {
        val alive = aliveAlbums.toHashSet()
        return list.mapNotNull { g ->
            val left = g.albums.filter { it in alive }
            when {
                left.isEmpty() -> null
                left.size == g.albums.size -> g
                else -> g.copy(albums = left)
            }
        }
    }

    fun groupOf(list: List<AlbumGroup>, album: String): AlbumGroup? =
        list.firstOrNull { album in it.albums }

    /** 저장된 JSON 을 읽는다. 깨진 항목은 버리고 나머지를 살린다. */
    fun parse(json: String?): List<AlbumGroup> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<AlbumGroup>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isEmpty()) continue
                val albumsArr = o.optJSONArray("albums") ?: JSONArray()
                val albums = ArrayList<String>(albumsArr.length())
                for (k in 0 until albumsArr.length()) {
                    val v = albumsArr.optString(k, "").trim()
                    if (v.isNotEmpty() && v !in albums) albums.add(v)
                }
                if (albums.isEmpty()) continue
                out.add(AlbumGroup(name, albums))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun serialize(list: List<AlbumGroup>): String {
        val arr = JSONArray()
        for (g in list) {
            val albums = JSONArray()
            for (a in g.albums) albums.put(a)
            arr.put(JSONObject().apply {
                put("name", g.name)
                put("albums", albums)
            })
        }
        return arr.toString()
    }
}
