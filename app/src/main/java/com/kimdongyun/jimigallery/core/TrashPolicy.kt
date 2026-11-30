package com.kimdongyun.jimigallery.core

/**
 * 휴지통 규칙 — v2.2.2 부터 안드로이드 11(API 30) 이상은 **폰 공용 휴지통**을 쓴다.
 *
 * 왜: 예전(v2.2.1 이하)에는 앱 안 목록에서만 감추는 방식이라 지미 갤러리에서 지운 사진이
 * 삼성 갤러리에는 그대로 남아, 같은 사진을 두 번 지워야 했다. 공용 휴지통
 * (`MediaStore.createTrashRequest`)으로 옮기면 폰의 모든 갤러리에서 한 번에 빠지고,
 * 삼성 갤러리의 휴지통과도 같은 곳을 쓴다.
 *
 * 화면·안드로이드 API 와 상관없는 규칙(기준 SDK·묶음 크기·안내 문구)만 여기 둔다 → 단위 테스트.
 */
object TrashPolicy {

    /** 공용 휴지통을 쓸 수 있는 첫 안드로이드 버전(11 = API 30). */
    const val SYSTEM_TRASH_FROM_SDK = 30

    /**
     * `MediaStore.createTrashRequest` / `createDeleteRequest` 한 번에 넘길 수 있는 URI 수.
     * 안드로이드 문서의 상한은 2,000개다. 지미 갤러리는 그보다 작게(800) 나눠 확인창을 띄운다 —
     * 사진 4,683장처럼 많은 양도 차례로 처리하고, 확인창 하나가 너무 무거워지지 않게 한다.
     */
    const val MAX_REQUEST_URIS = 2_000
    const val BATCH_SIZE = 800

    /** 이 안드로이드 버전에서 공용 휴지통을 쓸 수 있는가. */
    fun usesSystemTrash(sdkInt: Int): Boolean = sdkInt >= SYSTEM_TRASH_FROM_SDK

    /** 한 번에 띄울 확인창 묶음 수(0장이면 0). */
    fun batchCount(total: Int, size: Int = BATCH_SIZE): Int {
        if (total <= 0 || size <= 0) return 0
        return (total + size - 1) / size
    }

    /** 목록을 확인창 크기로 나눈다. 순서를 지킨다. */
    fun <T> chunk(items: List<T>, size: Int = BATCH_SIZE): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        val step = if (size <= 0) items.size else size
        return items.chunked(step)
    }

    // ------------------------------------------------------------ 안내 문구
    /** 휴지통 화면 부제. 공용 휴지통이면 한 번 지우면 두 앱에서 함께 빠진다는 것을 알린다. */
    fun subtitle(system: Boolean): String =
        if (system) "폰 공용 휴지통 · 30일 보관 · 삼성 갤러리에서도 빠집니다"
        else "30일 동안 보관 · 복원하면 바로 돌아옵니다"

    fun moveTitle(count: Int): String = "${count}개를 휴지통으로 옮길까요?"

    /** 휴지통으로 옮기기 전 확인창 본문. */
    fun moveMessage(system: Boolean): String =
        if (system) "폰 공용 휴지통으로 옮깁니다.\n" +
            "지미 갤러리와 삼성 갤러리에서 바로 빠집니다.\n" +
            "30일 뒤 폰이 자동으로 지우고, 그 전에는 지미 갤러리 휴지통에서 언제든 복원할 수 있습니다."
        else "30일 동안 복원할 수 있습니다.\n" +
            "파일은 지워지지 않고 갤러리에서만 감춥니다.\n" +
            "휴지통에서 영구 삭제하면 그때 실제로 지워집니다."

    /** 휴지통 화면 위쪽 안내. */
    fun screenInfo(system: Boolean): String =
        if (system) "지미 갤러리에서 지운 사진은 폰 공용 휴지통에 있습니다.\n" +
            "삼성 갤러리 목록에서는 바로 빠지고, 30일이 지나면 폰이 자동으로 지웁니다.\n" +
            "사진을 골라 아래에서 복원하거나 영구 삭제하세요."
        else "사진을 골라 아래에서 복원하거나 영구 삭제하세요.\n" +
            "30일이 지나도 저절로 지워지지 않습니다."

    /** 예전(앱 안) 휴지통 기록이 남아 있을 때의 안내. */
    fun legacyNotice(count: Int): String =
        "예전 버전 앱 휴지통에 남은 ${count}장이 있습니다.\n" +
            "[공용 휴지통으로 옮기기]를 누르면 폰 휴지통으로 모아 한 곳에서 관리합니다."

    fun legacyMigrateLabel(count: Int): String = "공용 휴지통으로 옮기기 (${count}장)"

    fun moveDone(count: Int): String = "${count}개를 폰 휴지통으로 옮겼습니다 · 삼성 갤러리에서도 빠졌습니다"

    fun moveDoneLegacy(count: Int): String = "${count}개를 휴지통으로 옮겼습니다 · 30일 동안 복원할 수 있습니다"

    fun restoreDone(count: Int): String = "${count}개를 복원했습니다"

    fun deleteDone(count: Int): String = "${count}장 영구 삭제"

    /** 남은 날(0 이면 오늘 사라짐). [expiresAt]·[now] 는 ms. */
    fun daysLeft(expiresAt: Long, now: Long): Int {
        if (expiresAt <= 0L) return 0
        val left = expiresAt - now
        if (left <= 0L) return 0
        return ((left + DAY_MS - 1) / DAY_MS).toInt()
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L
}
