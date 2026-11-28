package com.kimdongyun.jimigallery

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.kimdongyun.jimigallery.core.PhotoInfo

/** MediaStore 에서 사진 목록을 읽는다. 원본은 절대 서버로 보내지 않는다. */
class PhotoRepository(private val ctx: Context) {

    fun collectionUri(): Uri =
        if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

    fun uriFor(id: Long): Uri = ContentUris.withAppendedId(collectionUri(), id)

    fun loadAll(): List<PhotoInfo> = query(null, null).sortedByDescending { it.time }

    /** 작업으로 넘긴 사진 ID 만 읽는다(백그라운드 업로드용). 넘긴 순서를 지킨다. */
    fun loadByIds(ids: List<Long>): List<PhotoInfo> {
        if (ids.isEmpty()) return emptyList()
        val found = HashMap<Long, PhotoInfo>(ids.size * 2)
        val col = MediaStore.Images.Media._ID
        for (chunk in ids.chunked(400)) {
            val args = chunk.map { it.toString() }.toTypedArray()
            val selection = col + " IN (" + args.joinToString(",") { "?" } + ")"
            for (p in query(selection, args)) found[p.id] = p
        }
        return ids.mapNotNull { found[it] }
    }

    private fun query(selection: String?, selectionArgs: Array<String>?): List<PhotoInfo> {
        val cols = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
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
        val out = ArrayList<PhotoInfo>(2048)
        try {
            ctx.contentResolver.query(
                collectionUri(), cols.toTypedArray(), selection, selectionArgs,
                MediaStore.Images.Media.DATE_TAKEN + " DESC"
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val iMod = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val iPath = if (Build.VERSION.SDK_INT >= 29)
                    c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH) else 8

                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val mod = c.getLong(iMod) * 1000L
                    val path = when {
                        Build.VERSION.SDK_INT >= 29 -> c.getString(iPath) ?: ""
                        else -> c.getString(iPath)?.substringBeforeLast('/')?.plus("/") ?: ""
                    }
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
                            relPath = path
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: Exception) {
            return emptyList()
        }
        return out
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
