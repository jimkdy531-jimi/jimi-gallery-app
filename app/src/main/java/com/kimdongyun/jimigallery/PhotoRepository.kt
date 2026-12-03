package com.kimdongyun.jimigallery

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.kimdongyun.jimigallery.core.DateFix
import com.kimdongyun.jimigallery.core.MediaKind
import com.kimdongyun.jimigallery.core.PhotoDateFixes
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TrashPolicy

/** 사진 접근 권한 상태. Android 14+ 의 '일부 사진만 허용'을 '전체 허용'과 구분한다. */
enum class PhotoAccess {
    ALL,              // 모든 사진 읽기 허용
    PARTIAL_SELECTED, // READ_MEDIA_VISUAL_USER_SELECTED 만 허용 — 고른 사진만 보임
    NONE              // 권한 없음
}

/** MediaStore 조회에서 휴지통 항목을 어떻게 다를지(v2.2.2). */
enum class TrashQuery {
    /** 휴지통에 넣은 것은 빼고 보여 준다(갤러리 기본 목록). */
    EXCEPT,
    /** 휴지통에 넣은 것만 보여 준다(휴지통 화면). */
    ONLY
}

/** MediaStore 에서 사진·동영상 목록을 읽는다. 원본은 절대 서버로 보내지 않는다. */
class PhotoRepository(private val ctx: Context) {

    /**
     * 지금 사진 접근이 어느 수준인지.
     * '일부 사진만 허용'이면 MediaStore 조회는 되지만 고르지 않은 사진의 URI 는 열리지 않아
     * 썸네일 생성이 실패한다 — 상태 안내에 이 구분을 쓴다.
     */
    fun accessState(): PhotoAccess {
        if (Build.VERSION.SDK_INT >= 33) {
            if (granted(Manifest.permission.READ_MEDIA_IMAGES)) return PhotoAccess.ALL
            if (Build.VERSION.SDK_INT >= 34 &&
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            ) {
                return PhotoAccess.PARTIAL_SELECTED
            }
            return PhotoAccess.NONE
        }
        @Suppress("DEPRECATION")
        val legacy = Manifest.permission.READ_EXTERNAL_STORAGE
        return if (granted(legacy)) PhotoAccess.ALL else PhotoAccess.NONE
    }

    /** v2.0.0: 동영상까지 읽을 수 있는가(Android 13+ 는 별도 권한). */
    fun hasVideoAccess(): Boolean {
        if (Build.VERSION.SDK_INT >= 33) return granted(Manifest.permission.READ_MEDIA_VIDEO)
        return accessState() == PhotoAccess.ALL
    }

    private fun granted(permission: String): Boolean =
        ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun collectionUri(): Uri =
        if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

    fun videoCollectionUri(): Uri =
        if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

    fun uriFor(id: Long): Uri = ContentUris.withAppendedId(collectionUri(), id)

    fun videoUriFor(id: Long): Uri = ContentUris.withAppendedId(videoCollectionUri(), id)

    /** 사진만(지미에게 보내는 대상). */
    fun loadAll(): List<PhotoInfo> = queryImages(null, null).sortedByDescending { it.time }

    /** 사진 + 동영상 — 갤러리 화면에 보여 주는 전체 목록. 휴지통에 넣은 사진은 빠진다. */
    fun loadMedia(): List<PhotoInfo> {
        val images = queryImages(null, null)
        val videos = try {
            loadVideos()
        } catch (e: SecurityException) {
            emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val merged = (images + videos).sortedByDescending { it.time }
        // v2.2.6 — 목록을 다 읽었으니, 사라진 사진의 '기억한 날짜'를 정리한다.
        if (merged.isNotEmpty()) {
            runCatching { AppPrefs(ctx).pruneDateFixes(merged.mapTo(HashSet()) { it.id }) }
        }
        return merged
    }

    /**
     * v2.2.2 — 지금 폰 공용 휴지통에 있는 사진·동영상만 읽는다(안드로이드 11+).
     * 휴지통 화면이 이 목록을 보여 준다. 안드로이드 10 이하에서는 빈 목록.
     */
    fun loadTrashed(): List<PhotoInfo> {
        if (!TrashPolicy.usesSystemTrash(Build.VERSION.SDK_INT)) return emptyList()
        val images = runCatching { queryImages(null, null, TrashQuery.ONLY) }.getOrDefault(emptyList())
        val videos = runCatching { queryVideos(TrashQuery.ONLY) }.getOrDefault(emptyList())
        return (images + videos).sortedByDescending { it.time }
    }

    /** 작업으로 넘긴 사진 ID 만 읽는다(백그라운드 업로드용). 넘긴 순서를 지킨다. */
    fun loadByIds(ids: List<Long>): List<PhotoInfo> {
        if (ids.isEmpty()) return emptyList()
        val found = HashMap<Long, PhotoInfo>(ids.size * 2)
        val col = MediaStore.Images.Media._ID
        for (chunk in ids.chunked(400)) {
            val args = chunk.map { it.toString() }.toTypedArray()
            val selection = col + " IN (" + args.joinToString(",") { "?" } + ")"
            for (p in queryImages(selection, args)) found[p.id] = p
        }
        return ids.mapNotNull { found[it] }
    }

    /** v2.0.0: 휴지통·검색처럼 사진과 동영상을 섞어 ID 로 다시 읽을 때. */
    fun loadMediaByIds(ids: List<Long>): List<PhotoInfo> {
        if (ids.isEmpty()) return emptyList()
        val wanted = ids.toSet()
        return loadMedia().filter { it.id in wanted }
    }

    /** 앱이 기억한 사진 날짜(v2.2.6) — 편집해 저장했는데 기기가 날짜를 바꾼 사진. */
    private fun dateFixes(): Map<Long, DateFix> =
        runCatching { AppPrefs(ctx).dateFixes() }.getOrDefault(emptyMap())

    private fun queryImages(
        selection: String?,
        selectionArgs: Array<String>?,
        trash: TrashQuery = TrashQuery.EXCEPT
    ): List<PhotoInfo> {
        val cols = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        if (Build.VERSION.SDK_INT >= 29) {
            cols.add(MediaStore.Images.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            cols.add(MediaStore.Images.Media.DATA)
        }
        if (Build.VERSION.SDK_INT >= 30) cols.add(MediaStore.MediaColumns.DATE_EXPIRES)
        val out = ArrayList<PhotoInfo>(2048)
        try {
            queryCursor(collectionUri(), cols, trash, selection, selectionArgs,
                MediaStore.Images.Media.DATE_TAKEN + " DESC")?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val iMod = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val iAdded = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val iPath = if (Build.VERSION.SDK_INT >= 29)
                    c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH) else 8
                val iExpires = if (Build.VERSION.SDK_INT >= 30)
                    c.getColumnIndex(MediaStore.MediaColumns.DATE_EXPIRES) else -1

                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val mod = c.getLong(iMod) * 1000L
                    val path = when {
                        Build.VERSION.SDK_INT >= 29 -> c.getString(iPath) ?: ""
                        else -> c.getString(iPath)?.substringBeforeLast('/')?.plus("/") ?: ""
                    }
                    // DATE_EXPIRES 는 초 단위다. 휴지통 항목일 때만 채워진다.
                    val expires = if (iExpires >= 0) c.getLong(iExpires) * 1000L else 0L
                    out.add(
                        PhotoInfo(
                            id = id,
                            uriString = uriFor(id).toString(),
                            name = c.getString(iName) ?: "사진 $id",
                            mime = c.getString(iMime) ?: "image/jpeg",
                            takenAt = c.getLong(iTaken),
                            modifiedAt = mod,
                            size = c.getLong(iSize),
                            width = c.getInt(iW),
                            height = c.getInt(iH),
                            bucket = c.getString(iBucket) ?: "기타",
                            relPath = path,
                            kind = MediaKind.IMAGE,
                            trashed = trash == TrashQuery.ONLY,
                            expiresAt = expires,
                            dateAddedSec = c.getLong(iAdded)
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: Exception) {
            return emptyList()
        }
        return PhotoDateFixes.apply(out, dateFixes())
    }

    /** 동영상만 읽는다(사진은 [loadAll]). */
    fun loadVideos(): List<PhotoInfo> = queryVideos()

    private fun queryVideos(trash: TrashQuery = TrashQuery.EXCEPT): List<PhotoInfo> {
        val cols = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATE_TAKEN,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DURATION
        )
        if (Build.VERSION.SDK_INT >= 29) {
            cols.add(MediaStore.Video.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            cols.add(MediaStore.Video.Media.DATA)
        }
        val out = ArrayList<PhotoInfo>(256)
        queryCursor(
            videoCollectionUri(), cols, trash, null, null,
            MediaStore.Video.Media.DATE_TAKEN + " DESC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
            val iMod = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val iW = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
            val iBucket = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val iPath = if (Build.VERSION.SDK_INT >= 29)
                c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else 8
            val iExpires = if (Build.VERSION.SDK_INT >= 30)
                c.getColumnIndex(MediaStore.MediaColumns.DATE_EXPIRES) else -1
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val path = when {
                    Build.VERSION.SDK_INT >= 29 -> c.getString(iPath) ?: ""
                    else -> c.getString(iPath)?.substringBeforeLast('/')?.plus("/") ?: ""
                }
                val expires = if (iExpires >= 0) c.getLong(iExpires) * 1000L else 0L
                out.add(
                    PhotoInfo(
                        id = id,
                        uriString = videoUriFor(id).toString(),
                        name = c.getString(iName) ?: "동영상 $id",
                        mime = c.getString(iMime) ?: "video/mp4",
                        takenAt = c.getLong(iTaken),
                        modifiedAt = c.getLong(iMod) * 1000L,
                        size = c.getLong(iSize),
                        width = c.getInt(iW),
                        height = c.getInt(iH),
                        bucket = c.getString(iBucket) ?: "동영상",
                        relPath = path,
                        kind = MediaKind.VIDEO,
                        durationMs = c.getLong(iDur),
                        trashed = trash == TrashQuery.ONLY,
                        expiresAt = expires,
                        dateAddedSec = c.getLong(iAdded)
                    )
                )
            }
        }
        return PhotoDateFixes.apply(out, dateFixes())
    }

    /**
     * v2.2.2 — 휴지통 항목을 빼거나(EXCEPT) 휴지통 항목만(ONLY) 읽는 MediaStore 조회.
     *
     * 안드로이드 11(API 30)+ 에서는 `IS_TRASHED` 를 selection 문자열로 쓰지 않고
     * `QUERY_ARG_MATCH_TRASHED` 로 넘기게 되어 있다. 그래서 Bundle 조회를 쓰고, 기기가
     * 이 인자를 받지 않으면 null 을 돌려준다(휴지통만 보기에서는 엉뚱한 목록을 보여 주지 않는다).
     * 기본 조회(EXCEPT)는 Bundle 조회가 실패해도 안드로이드 11+ 는 휴지통을 빼고 주므로
     * 예전 방식(selection)으로 되돌린다.
     */
    private fun queryCursor(
        uri: Uri,
        cols: List<String>,
        trash: TrashQuery,
        selection: String?,
        selectionArgs: Array<String>?,
        sort: String
    ): android.database.Cursor? {
        val resolver: ContentResolver = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= 30) {
            val args = Bundle().apply {
                putInt(
                    MediaStore.QUERY_ARG_MATCH_TRASHED,
                    if (trash == TrashQuery.ONLY) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE
                )
                if (!selection.isNullOrBlank()) {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    selectionArgs?.let { putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, it) }
                }
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sort)
            }
            try {
                return resolver.query(uri, cols.toTypedArray(), args, null)
            } catch (e: Exception) {
                if (trash == TrashQuery.ONLY) return null
            }
        }
        return resolver.query(uri, cols.toTypedArray(), selection, selectionArgs, sort)
    }

    /** 폴더(버킷)별 요약. */
    fun folders(photos: List<PhotoInfo>): List<Triple<String, Int, Long>> {
        val m = LinkedHashMap<String, Pair<Int, Long>>()
        for (p in photos) {
            val cur = m[p.bucket] ?: (0 to 0L)
            m[p.bucket] = (cur.first + 1) to (cur.second + p.size)
        }
        return m.entries.sortedByDescending { it.value.second }
            .map { Triple(it.key, it.value.first, it.value.second) }
    }
}
