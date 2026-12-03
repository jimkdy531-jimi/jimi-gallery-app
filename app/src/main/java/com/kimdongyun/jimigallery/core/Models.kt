package com.kimdongyun.jimigallery.core

/** 사진·동영상 구분. */
enum class MediaKind { IMAGE, VIDEO }

/** 사진 한 장의 메타데이터. Android 클래스에 기대지 않아 단위 테스트가 가능하다. */
data class PhotoInfo(
    val id: Long,
    val uriString: String,
    val name: String,
    val mime: String,
    val takenAt: Long,
    val modifiedAt: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val bucket: String,
    val relPath: String,
    /** v2.0.0: 사진(IMAGE)과 동영상(VIDEO)을 같은 그리드에서 다룬다. */
    val kind: MediaKind = MediaKind.IMAGE,
    /** 동영상 길이(ms). 사진은 0. */
    val durationMs: Long = 0,
    /** v2.2.2: 지금 폰 공용 휴지통(`IS_TRASHED = 1`)에 있는 항목인가. */
    val trashed: Boolean = false,
    /** 폰이 자동으로 지울 시각(ms, `DATE_EXPIRES`). 휴지통 항목이 아니면 0. */
    val expiresAt: Long = 0,
    /**
     * v2.2.6 — 앱이 직접 기억하는 날짜(ms). 편집해 저장한 사진은 기기(MediaStore)가
     * 촬영일·수정일을 다시 계산하며 '오늘'로 바꿔 버릴 수 있어, 앱이 저장 직후 원래
     * 날짜를 적어 두고 그 값을 목록의 기준으로 쓴다. 0 이면 기억한 값이 없다.
     */
    val timeOverride: Long = 0,
    /** v2.2.6 — 그 사진 줄의 `DATE_ADDED`(초). 앱이 기억한 날짜를 쓸지 가리는 표다. */
    val dateAddedSec: Long = 0
) {
    /**
     * 목록에 보이는 날짜 — 앱이 기억한 날짜([timeOverride]) → 촬영일 → 수정일.
     * 이 값 하나로 정렬·날짜 묶음·정보 창이 모두 움직인다.
     */
    val time: Long
        get() = when {
            timeOverride > 0 -> timeOverride
            takenAt > 0 -> takenAt
            else -> modifiedAt
        }

    /** 앱이 날짜를 직접 기억하고 있는 사진인가(편집해 저장한 사진). */
    val hasFixedDate: Boolean get() = timeOverride > 0

    val isVideo: Boolean get() = kind == MediaKind.VIDEO

    val isScreenshot: Boolean
        get() = !isVideo && (name.startsWith("Screenshot", true) ||
            name.contains("스크린샷") ||
            bucket.contains("Screenshot", true) ||
            bucket.contains("스크린샷"))

    val pixels: Long get() = width.toLong() * height.toLong()
}

/** 지미(서버)에게 올리는 업로드 단위. */
data class UploadItem(
    val photo: PhotoInfo,
    val thumbBase64: String,
    val thumbBytes: Int,
    val categoryGuess: String
)

/** 앱이 서버에서 받은 정리안 한 줄. */
data class PlanItem(
    val photoId: String,
    val folder: String,
    val action: String, // move | keep | delete | drive
    val note: String,
    val driveBackup: Boolean
)

data class Plan(
    val summary: String,
    val createdAt: String,
    val items: List<PlanItem>
) {
    fun countByFolder(): Map<String, Int> {
        val m = LinkedHashMap<String, Int>()
        for (it in items) {
            if (it.folder.isNotBlank() && it.action != "delete") {
                m[it.folder] = (m[it.folder] ?: 0) + 1
            }
        }
        return m
    }

    fun countAction(action: String): Int = items.count { it.action == action }

    fun driveTargets(): List<PlanItem> = items.filter { it.driveBackup || it.action == "drive" }
}
