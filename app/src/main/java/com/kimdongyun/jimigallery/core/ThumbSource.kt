package com.kimdongyun.jimigallery.core

/**
 * 썸네일을 만들 때 어느 URI 를 어떤 순서로 시도할지, 그리고 실패 이유를 어떻게 적을지 모은 곳.
 *
 * Android 16 갤럭시 계열에서 사진이 한 장도 안 올라간 원인이 'URI 하나가 열리지 않는데
 * 조용히 null 로 넘어간 것'이어서, 후보 URI·폴백 순서·예외 표기를 순수 Kotlin 으로 떼어
 * 단위 테스트로 검증한다. (Android 클래스에 기대지 않는다)
 */
object ThumbSource {

    /** ImageDecoder 폴백을 쓸 수 있는 최소 API. (Android 9 = API 28) */
    const val IMAGE_DECODER_MIN_SDK = 28

    /** MediaStore 기본(외부 저장소) 이미지 컬렉션. */
    const val EXTERNAL_IMAGES = "content://media/external/images/media"

    fun supportsImageDecoder(sdkInt: Int): Boolean = sdkInt >= IMAGE_DECODER_MIN_SDK

    /**
     * 한 장의 사진에 대해 시도할 content URI 후보(우선순위 순).
     *
     * 1) MediaStore 에서 읽어 둔 원래 URI
     * 2) `content://media/external/images/media/{id}` — 원래 URI 가 다른 볼륨(SD 카드·external_primary)을
     *    가리켜 열리지 않을 때 한 번 더 시도한다.
     *
     * 같은 값이면 한 번만 남긴다.
     */
    fun candidates(uriString: String, id: Long): List<String> {
        val out = LinkedHashSet<String>(2)
        val primary = uriString.trim()
        if (primary.isNotEmpty()) out.add(primary)
        if (id > 0) out.add("$EXTERNAL_IMAGES/$id")
        return out.toList()
    }

    /** 예외를 한 줄 사유로. 클래스명과 메시지를 모두 남겨 현장에서 원인을 알 수 있게 한다. */
    fun describe(e: Throwable): String {
        val msg = e.message?.trim()
        val cls = e.javaClass.simpleName.ifBlank { e.javaClass.name }
        return if (msg.isNullOrEmpty()) "$cls: 메시지 없음" else "$cls: $msg"
    }
}
