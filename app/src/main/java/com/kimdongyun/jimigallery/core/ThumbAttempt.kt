package com.kimdongyun.jimigallery.core

/**
 * 썸네일 한 장을 만들 때의 시도 기록.
 *
 * v1.0.1 버그의 핵심은 "실패하면 아무 이유 없이 null" 이었다. 어느 단계(사진 열기 /
 * BitmapFactory / ImageDecoder / JPEG 변환)에서 무슨 예외가 났는지 순서대로 모아
 * [failure] 로 돌려준다. Android 클래스에 기대지 않아 단위 테스트로 검증한다.
 */
class ThumbAttempt(private val photo: PhotoInfo) {

    private val reasons = ArrayList<String>(4)

    val count: Int get() = reasons.size
    val isEmpty: Boolean get() = reasons.isEmpty()

    fun record(reason: String) {
        if (reason.isNotBlank()) reasons.add(reason)
    }

    /** "사진 열기 실패 FileNotFoundException: ..." 처럼 단계 이름과 예외를 붙여 남긴다. */
    fun record(stage: String, e: Throwable) {
        record("$stage " + ThumbSource.describe(e))
    }

    fun summary(): String =
        if (reasons.isEmpty()) "썸네일을 만들지 못했습니다" else reasons.joinToString(" / ")

    fun failure(): ThumbFailure =
        ThumbFailure(photoName = photo.name, mime = photo.mime, reason = summary())

    /** 디버그·테스트용 사유 목록 사본. */
    fun reasons(): List<String> = reasons.toList()
}
