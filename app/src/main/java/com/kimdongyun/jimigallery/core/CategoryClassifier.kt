package com.kimdongyun.jimigallery.core

/**
 * 사진을 주제별 폴더로 나누는 기본 규칙(앱이 혼자서도 쓸 수 있는 추정값).
 * 진짜 판단은 지미가 썸네일을 보고 내리고, 이 규칙은 '지미 없이 바로 정리'와 업로드 힌트로만 쓴다.
 */
object CategoryClassifier {

    val DEFAULT_CATEGORIES = listOf(
        "가족", "부동산·토지", "세방·업무", "영수증·계약서", "차량·버스", "일상", "스크린샷"
    )

    private val receiptWords = listOf(
        "영수증", "계약", "계약서", "등기", "세금계산서", "고지서", "납부", "청구서", "견적",
        "invoice", "receipt", "statement", "bill"
    )
    private val sebangWords = listOf(
        "세방", "만리동", "임대", "전기료", "전기요금", "관리비", "빌딩", "임차", "상가", "호실"
    )
    private val estateWords = listOf(
        "부동산", "토지", "땅", "퇴촌", "서산", "장호원", "이천", "광주", "등기부", "건축", "대지", "농지"
    )
    private val vehicleWords = listOf(
        "버스", "n75", "차량", "자동차", "주유", "계기판", "운행", "주차", "차고", "번호판", "세차"
    )
    private val familyWords = listOf(
        "가족", "지효", "서준", "현아", "생일", "여행", "나들이", "아들", "딸", "엄마", "아빠", "할머니", "할아버지"
    )

    fun classify(photo: PhotoInfo): String = classify(photo.name, photo.bucket, photo.relPath)

    fun classify(photo: PhotoInfo, categories: List<String>): String =
        classify(photo.name, photo.bucket, photo.relPath, categories)

    fun classify(name: String, bucket: String, relPath: String, categories: List<String> = DEFAULT_CATEGORIES): String {
        val hay = (name + " " + bucket + " " + relPath).lowercase()

        fun hit(words: List<String>) = words.any { hay.contains(it.lowercase()) }

        val picked = when {
            name.startsWith("screenshot", true) ||
                hay.contains("스크린샷") ||
                bucket.contains("screenshot", true) -> "스크린샷"
            hit(receiptWords) -> "영수증·계약서"
            hit(estateWords) -> "부동산·토지"
            hit(sebangWords) -> "세방·업무"
            hit(vehicleWords) -> "차량·버스"
            hit(familyWords) -> "가족"
            else -> "일상"
        }
        // 사용자가 카테고리 목록을 바꿨을 때 없는 이름이면 '일상'으로.
        return if (picked in categories || categories.isEmpty()) picked
        else categories.firstOrNull { it == "일상" }
            ?: categories.firstOrNull { it == "기타" }
            ?: categories.first()
    }

    /** 화면에서 쓰는 분류 요약: (폴더, 장수) 내림차순. */
    fun summarize(photos: List<PhotoInfo>): List<Pair<String, Int>> {
        val m = HashMap<String, Int>()
        for (p in photos) m[classify(p)] = (m[classify(p)] ?: 0) + 1
        return m.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
}
