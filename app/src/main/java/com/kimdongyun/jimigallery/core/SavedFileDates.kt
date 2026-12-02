package com.kimdongyun.jimigallery.core

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime

/**
 * v2.2.4 — 저장한 사진 파일의 '수정한 시각'(mtime)을 원본으로 되돌리는 일.
 *
 * 안드로이드 11+ 의 사진 목록(MediaProvider)은 앱이 MediaStore 의 `DATE_TAKEN`·`DATE_MODIFIED` 를
 * 바꾸는 요청을 그대로 받아 주지 않는다. 그 값들은 "스캐너가 파일에서 읽어 채우는 값"이라
 * 앱이 넣은 값은 무시되고 파일을 다시 읽은 값으로 덮어써진다.
 * 그래서 파일 자체의 수정 시각을 원래대로 돌려 놓아야 다음 스캔이 옛 날짜를 읽는다.
 */
object SavedFileDates {

    /**
     * MediaStore 의 볼륨·상대 경로·이름으로 실제 파일 경로를 만든다.
     * 이름이 없으면 null. 기본 볼륨(`external_primary`·`external`)은 [primaryRoot] 를 쓴다.
     */
    fun pathFor(
        primaryRoot: String,
        volume: String?,
        relPath: String?,
        name: String?
    ): String? {
        val file = (name ?: "").trim()
        if (file.isEmpty()) return null
        if (file.contains('/')) return null
        val root = when {
            volume.isNullOrBlank() -> primaryRoot
            volume == "external_primary" || volume == "external" -> primaryRoot
            else -> "/storage/$volume"
        }
        if (root.isBlank()) return null
        val rel = (relPath ?: "").trim().trim('/')
        val prefix = if (rel.isEmpty()) "" else "$rel/"
        return root.trimEnd('/') + "/" + prefix + file
    }

    /** 파일의 수정 시각(ms). 파일이 없으면 0. */
    fun modifiedOf(path: String?): Long {
        if (path.isNullOrBlank()) return 0L
        return try {
            val f = File(path)
            if (f.exists()) f.lastModified() else 0L
        } catch (e: Exception) {
            0L
        }
    }

    /** 파일 수정 시각을 [ms] 로 되돌린다. 되돌렸으면 true. */
    fun setModified(path: String?, ms: Long): Boolean {
        if (path.isNullOrBlank() || ms <= 0) return false
        val f = try {
            File(path)
        } catch (e: Exception) {
            return false
        }
        if (!f.exists()) return false
        if (f.setLastModified(ms)) return true
        // setLastModified 가 막힌 기기에서는 java.nio 로 한 번 더 시도한다(안드로이드 8+).
        return try {
            Files.setLastModifiedTime(f.toPath(), FileTime.fromMillis(ms))
            true
        } catch (e: Exception) {
            false
        } catch (e: Error) {
            false
        }
    }
}
