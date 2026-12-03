package com.kimdongyun.jimigallery

import android.content.Context
import com.kimdongyun.jimigallery.core.AlbumGroup
import com.kimdongyun.jimigallery.core.AlbumGroups
import com.kimdongyun.jimigallery.core.AlbumOrder
import com.kimdongyun.jimigallery.core.CategoryClassifier
import com.kimdongyun.jimigallery.core.DateFix
import com.kimdongyun.jimigallery.core.PhotoDateFixes
import com.kimdongyun.jimigallery.core.PhotoOrder
import com.kimdongyun.jimigallery.core.TrashEntry
import com.kimdongyun.jimigallery.core.TrashLog
import com.kimdongyun.jimigallery.core.ViewMode

class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("jimi_gallery", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) = sp.edit().putString(KEY_SERVER, v.trim().trimEnd('/')).apply()

    var apiToken: String
        get() = sp.getString(KEY_TOKEN, "") ?: ""
        set(v) = sp.edit().putString(KEY_TOKEN, v.trim()).apply()

    var treeUri: String?
        get() = sp.getString(KEY_TREE, null)
        set(v) = sp.edit().putString(KEY_TREE, v).apply()

    var sessionId: String?
        get() = sp.getString(KEY_SESSION, null)
        set(v) = sp.edit().putString(KEY_SESSION, v).apply()

    var lastPlanJson: String?
        get() = sp.getString(KEY_PLAN, null)
        set(v) = sp.edit().putString(KEY_PLAN, v).apply()

    var categories: List<String>
        get() {
            val raw = sp.getString(KEY_CATEGORIES, null) ?: return CategoryClassifier.DEFAULT_CATEGORIES
            val list = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            return if (list.isEmpty()) CategoryClassifier.DEFAULT_CATEGORIES else list
        }
        set(v) = sp.edit().putString(KEY_CATEGORIES, v.joinToString(",")).apply()

    // ------------------------------------------------------------ 즐겨찾기(★)
    // v1.0.x 의 '중요 ★' 와 같은 저장소를 쓴다. 기존 표시가 그대로 즐겨찾기로 이어진다.
    fun favoriteIds(): Set<String> {
        val raw = sp.getString(KEY_IMPORTANT, "") ?: ""
        return raw.split(",").filter { it.isNotBlank() }.toMutableSet()
    }

    fun isFavorite(id: Long): Boolean = favoriteIds().contains(id.toString())

    /** 즐겨찾기 번호만 모은 집합 — 그리드가 칸마다 문자열을 쪼개지 않도록 한 번만 읽는다. */
    fun favoriteLongIds(): Set<Long> =
        sp.getString(KEY_IMPORTANT, "")
            ?.split(',', '\u0001')
            ?.mapNotNullTo(HashSet()) { it.trim().toLongOrNull() }
            ?: emptySet()

    /** 예전 이름 호환 — '중요'는 즐겨찾기와 같은 뜻이다. */
    fun isImportant(id: Long): Boolean = isFavorite(id)

    fun importantIds(): Set<String> = favoriteIds()

    fun setFavorite(id: Long, on: Boolean) {
        val set = favoriteIds().toMutableSet()
        if (on) set.add(id.toString()) else set.remove(id.toString())
        sp.edit().putString(KEY_IMPORTANT, set.joinToString(",")).apply()
    }

    fun toggleFavorite(id: Long) = setFavorite(id, !isFavorite(id))

    fun toggleImportant(id: Long) = toggleFavorite(id)

    fun setImportant(id: Long, on: Boolean) = setFavorite(id, on)

    // ------------------------------------------------------------ 그리드·보기 설정
    /** 그리드 열 수(3·4·5). 핀치 줌과 칩으로 바꾼다. */
    var gridColumns: Int
        get() = sp.getInt(KEY_COLUMNS, 3).coerceIn(3, 5)
        set(v) = sp.edit().putInt(KEY_COLUMNS, v.coerceIn(3, 5)).apply()

    var viewMode: ViewMode
        get() = when (sp.getString(KEY_VIEW_MODE, "day")) {
            "month" -> ViewMode.MONTH
            "year" -> ViewMode.YEAR
            else -> ViewMode.DAY
        }
        set(v) = sp.edit().putString(KEY_VIEW_MODE, v.name.lowercase()).apply()

    // ------------------------------------------------------------ v2.2.0 정렬·앨범 묶기·숨김
    /** 사진 정렬(최신순·오래된순·이름순·크기순). */
    var photoOrder: PhotoOrder
        get() = PhotoOrder.of(sp.getString(KEY_PHOTO_ORDER, PhotoOrder.NEWEST.name))
        set(v) = sp.edit().putString(KEY_PHOTO_ORDER, v.name).apply()

    /** 앨범 카드 정렬. */
    var albumOrder: AlbumOrder
        get() = AlbumOrder.of(sp.getString(KEY_ALBUM_ORDER, AlbumOrder.RECENT.name))
        set(v) = sp.edit().putString(KEY_ALBUM_ORDER, v.name).apply()

    /** 앨범 그룹(폴더 묶음). */
    fun albumGroups(): List<AlbumGroup> = AlbumGroups.parse(sp.getString(KEY_ALBUM_GROUPS, null))

    fun saveAlbumGroups(list: List<AlbumGroup>) {
        sp.edit().putString(KEY_ALBUM_GROUPS, AlbumGroups.serialize(list)).apply()
    }

    /** 숨긴 앨범(폴더 이름). */
    fun hiddenAlbums(): MutableSet<String> {
        val raw = sp.getString(KEY_HIDDEN_ALBUMS, "") ?: ""
        return raw.split("\u0001").filter { it.isNotBlank() }.toMutableSet()
    }

    fun isAlbumHidden(name: String): Boolean = hiddenAlbums().contains(name)

    fun setAlbumHidden(name: String, hidden: Boolean) {
        val set = hiddenAlbums()
        if (hidden) set.add(name) else set.remove(name)
        sp.edit().putString(KEY_HIDDEN_ALBUMS, set.joinToString("\u0001")).apply()
    }

    fun hiddenAlbumNames(): List<String> = hiddenAlbums().toList().sorted()

    /** 앨범 표시 이름(앱에서만 바뀐 이름). 실제 폴더 이름은 그대로다. */
    fun albumAlias(album: String): String? = sp.getString(KEY_ALIAS_PREFIX + album, null)

    fun setAlbumAlias(album: String, alias: String?) {
        val edit = sp.edit()
        if (alias.isNullOrBlank()) edit.remove(KEY_ALIAS_PREFIX + album)
        else edit.putString(KEY_ALIAS_PREFIX + album, alias)
        edit.apply()
    }

    // ------------------------------------------------------------ 앱 안 휴지통
    fun trashEntries(): List<TrashEntry> = TrashLog.parse(sp.getString(KEY_TRASH, null))

    fun saveTrash(list: List<TrashEntry>) {
        sp.edit().putString(KEY_TRASH, TrashLog.serialize(list)).apply()
    }

    fun addToTrash(entries: List<TrashEntry>): List<TrashEntry> {
        val merged = TrashLog.add(trashEntries(), entries)
        saveTrash(merged)
        return merged
    }

    fun restoreFromTrash(ids: Collection<Long>): List<TrashEntry> {
        val left = TrashLog.remove(trashEntries(), ids)
        saveTrash(left)
        return left
    }

    fun trashIds(): Set<Long> = trashEntries().mapTo(HashSet()) { it.id }

    // ------------------------------------------------------------ v2.2.6 앱이 기억하는 사진 날짜
    /**
     * 편집해 저장한 사진의 원래 날짜(ms) — 기기(MediaStore)가 날짜를 다시 계산해도
     * 이 앱의 목록은 원래 자리에 남게 한다. 표는 [com.kimdongyun.jimigallery.core.PhotoDateFixes] 참고.
     */
    fun dateFixes(): Map<Long, DateFix> = PhotoDateFixes.parse(sp.getString(KEY_DATE_FIXES, null))

    /** 사진 한 장의 날짜를 기억한다. */
    fun setDateFix(id: Long, anchorMs: Long, addedSec: Long = 0L) {
        if (id <= 0 || anchorMs <= 0) return
        val map = PhotoDateFixes.parse(sp.getString(KEY_DATE_FIXES, null))
        if (!PhotoDateFixes.upsert(map, id, anchorMs, addedSec, System.currentTimeMillis())) return
        sp.edit().putString(KEY_DATE_FIXES, PhotoDateFixes.serialize(map)).apply()
    }

    /** 목록을 다 읽은 뒤, 사라진 사진의 기억을 정리한다. */
    fun pruneDateFixes(alive: Set<Long>) {
        val raw = sp.getString(KEY_DATE_FIXES, null) ?: return
        val map = PhotoDateFixes.parse(raw)
        if (map.isEmpty()) return
        if (!PhotoDateFixes.prune(map, alive, System.currentTimeMillis())) return
        sp.edit().putString(KEY_DATE_FIXES, PhotoDateFixes.serialize(map)).apply()
    }

    companion object {
        const val DEFAULT_SERVER = "https://3-36-0-31.sslip.io/gallery"
        private const val KEY_SERVER = "server_url"
        private const val KEY_TOKEN = "api_token"
        private const val KEY_TREE = "sd_tree_uri"
        private const val KEY_SESSION = "session_id"
        private const val KEY_PLAN = "last_plan_json"
        private const val KEY_CATEGORIES = "categories"
        private const val KEY_IMPORTANT = "important_ids"
        private const val KEY_COLUMNS = "grid_columns"
        private const val KEY_VIEW_MODE = "view_mode"
        private const val KEY_PHOTO_ORDER = "photo_order"
        private const val KEY_ALBUM_ORDER = "album_order"
        private const val KEY_ALBUM_GROUPS = "album_groups_json"
        private const val KEY_HIDDEN_ALBUMS = "hidden_albums"
        private const val KEY_ALIAS_PREFIX = "album_alias:"
        private const val KEY_TRASH = "trash_json"
        private const val KEY_DATE_FIXES = "date_fixes"
    }
}
