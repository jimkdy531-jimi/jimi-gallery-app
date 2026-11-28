package com.kimdongyun.jimigallery.core

/**
 * 썸네일을 만들지 못한 사진 한 장의 기록.
 * 사진 이름·MIME·실패 이유(예외 클래스명과 메시지)를 남겨, 업로드가 0장으로 끝났을 때
 * 화면과 알림에서 "왜" 를 바로 말할 수 있게 한다.
 */
data class ThumbFailure(
    val photoName: String,
    val mime: String,
    val reason: String
) {
    /** `"IMG_0001.heic"(image/heic) ImageDecoder: DecodeException: ...` */
    val line: String get() = "\"$photoName\"($mime) $reason"
}

/** 업로드가 끝났을 때의 판정. complete=false 면 절대 '지미 분류 대기'로 넘기지 않는다. */
data class UploadVerdict(
    val complete: Boolean,
    val uploaded: Int,
    val failed: Int,
    val error: String?
)

/**
 * 업로드 결과 판정 규칙(순수 Kotlin).
 *
 * v1.0.1 까지는 썸네일이 전부 실패해도 `done += batch.size` 로 100% 를 만들고
 * `WAITING_JIMI`(지미 분류 대기)로 넘겨, 서버에 0장이 쌓인 채 "완료"로 보였다.
 * 이제는 실제로 서버에 올라간 장수가 0 이면 반드시 실패로 끝내고 원인을 남긴다.
 */
object UploadGuard {

    /** 결과 문구에 넣을 실패 사유 최대 개수. 나머지는 "외 N장"으로 줄인다. */
    const val MAX_REASONS = 3

    /** 여러 실패를 한 줄로 요약(사진 이름·MIME·이유). */
    fun summarize(failures: List<ThumbFailure>, limit: Int = MAX_REASONS): String {
        if (failures.isEmpty()) return ""
        val keep = if (limit < 1) 1 else limit
        val head = failures.take(keep).joinToString(" / ") { it.line }
        val rest = failures.size - minOf(keep, failures.size)
        return if (rest > 0) "$head 외 ${rest}장" else head
    }

    /** 0장 업로드 실패 문구. hint 는 권한 상태 같은 덧붙임. */
    fun zeroMessage(total: Int, failures: List<ThumbFailure>, hint: String? = null): String {
        val cause = if (failures.isEmpty()) "썸네일을 만들지 못했습니다." else summarize(failures)
        val tail = if (hint.isNullOrBlank()) "" else " · $hint"
        return "사진을 1장도 올리지 못했습니다 (총 ${total.coerceAtLeast(0)}장 중 0장 성공). 원인: $cause$tail"
    }

    /** 일부만 성공했을 때의 요약 문구. 예: "120장 중 115장 전송, 5장 건너뜀: ..." */
    fun partialMessage(
        total: Int,
        uploaded: Int,
        failures: List<ThumbFailure>,
        notes: List<String> = emptyList(),
        failedCount: Int = failures.size
    ): String {
        val sb = StringBuilder()
        sb.append("${total.coerceAtLeast(0)}장 중 ${uploaded.coerceAtLeast(0)}장 전송, ${failedCount.coerceAtLeast(failures.size)}장 건너뜀")
        val cause = summarize(failures)
        if (cause.isNotBlank()) sb.append(": ").append(cause)
        for (n in notes.filter { it.isNotBlank() }) sb.append(" / ").append(n)
        return sb.toString()
    }

    /**
     * 최종 판정.
     *
     * @param total   이번 작업으로 보내려던 사진 수
     * @param uploaded 실제로 서버에 올라간 장수(썸네일 업로드에 성공한 수, 또는 서버가 알려 준 장수)
     * @param failures 썸네일을 만들지 못한 사진들
     * @param notes   서버 저장 수 부족·권한 상태처럼 덧붙일 안내
     * @param failedCount 실제로 건너뛴 장수([failures] 는 화면용으로 일부만 담을 수 있다)
     */
    fun verdict(
        total: Int,
        uploaded: Int,
        failures: List<ThumbFailure>,
        notes: List<String> = emptyList(),
        failedCount: Int = failures.size
    ): UploadVerdict {
        val safeTotal = total.coerceAtLeast(0)
        val safeUploaded = uploaded.coerceAtLeast(0)
        val safeFailed = failedCount.coerceAtLeast(failures.size).coerceAtLeast(0)
        if (safeTotal == 0) {
            return UploadVerdict(false, 0, 0, "보낼 사진이 없습니다.")
        }
        if (safeUploaded == 0) {
            val hint = notes.filter { it.isNotBlank() }.joinToString(" · ")
            return UploadVerdict(
                complete = false,
                uploaded = 0,
                failed = if (safeFailed > 0) safeFailed else safeTotal,
                error = zeroMessage(safeTotal, failures, hint.ifBlank { null })
            )
        }
        if (safeFailed > 0 || notes.any { it.isNotBlank() }) {
            return UploadVerdict(
                complete = true,
                uploaded = safeUploaded,
                failed = safeFailed,
                error = partialMessage(safeTotal, safeUploaded, failures, notes, safeFailed)
            )
        }
        return UploadVerdict(true, safeUploaded, 0, null)
    }
}
