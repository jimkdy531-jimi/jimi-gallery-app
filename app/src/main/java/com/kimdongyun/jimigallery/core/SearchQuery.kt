package com.kimdongyun.jimigallery.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 검색어 해석.
 *
 * 파일 이름·폴더 이름뿐 아니라 날짜(연도·월·일)와 유형(동영상·즐겨찾기·스크린샷)으로도 찾는다.
 * 예) `2026`, `2026년`, `11월`, `2026-11`, `2026.11.28`, `동영상`, `즐겨찾기`, `버스 2026`
 */
data class SearchQuery(val raw: String) {

    val trimmed: String = raw.trim()

    /** 이름·폴더와 대조할 글자 조각. */
    val terms: List<String>

    val years: Set<Int>
    val months: Set<Int>
    /** `yyyyMMdd` 형태의 날짜. */
    val days: Set<String>
    val onlyVideos: Boolean
    val onlyFavorites: Boolean
    val onlyScreenshots: Boolean
    val onlyImages: Boolean

    /** 아무 조건도 없는 빈 검색인가. */
    val isEmpty: Boolean get() = trimmed.isEmpty()

    /** 날짜·유형 조건이 하나라도 있는가(머리글 안내에 쓴다). */
    val hasSmartFilter: Boolean
        get() = years.isNotEmpty() || months.isNotEmpty() || days.isNotEmpty() ||
            onlyVideos || onlyFavorites || onlyScreenshots || onlyImages

    init {
        val t = ArrayList<String>()
        val y = LinkedHashSet<Int>()
        val m = LinkedHashSet<Int>()
        val d = LinkedHashSet<String>()
        var videos = false
        var favorites = false
        var shots = false
        var images = false

        for (rawToken in trimmed.split(Regex("\\s+"))) {
            val token = rawToken.trim()
            if (token.isEmpty()) continue
            val lower = token.lowercase(Locale.KOREA)
            when {
                lower in TYPE_VIDEO -> videos = true
                lower in TYPE_FAVORITE -> favorites = true
                lower in TYPE_SCREENSHOT -> shots = true
                lower in TYPE_IMAGE -> images = true
                FULL_DATE.matches(token) -> {
                    val g = FULL_DATE.find(token)!!
                    val yy = g.groupValues[1].toInt()
                    val mm = g.groupValues[2].toInt()
                    val dd = g.groupValues[3].toInt()
                    if (mm in 1..12 && dd in 1..31) {
                        d.add(String.format(Locale.ROOT, "%04d%02d%02d", yy, mm, dd))
                    } else {
                        t.add(token)
                    }
                }
                YEAR_MONTH.matches(token) -> {
                    val g = YEAR_MONTH.find(token)!!
                    val yy = g.groupValues[1].toInt()
                    val mm = g.groupValues[2].toInt()
                    if (mm in 1..12) {
                        y.add(yy)
                        m.add(mm)
                    } else {
                        t.add(token)
                    }
                }
                YEAR.matches(token) -> {
                    val yy = YEAR.find(token)!!.groupValues[1].toInt()
                    if (yy in 1900..2999) y.add(yy) else t.add(token)
                }
                MONTH.matches(token) -> {
                    val mm = MONTH.find(token)!!.groupValues[1].toInt()
                    if (mm in 1..12) m.add(mm) else t.add(token)
                }
                else -> t.add(token)
            }
        }
        terms = t
        years = y
        months = m
        days = d
        onlyVideos = videos
        onlyFavorites = favorites
        onlyScreenshots = shots
        onlyImages = images
    }

    /**
     * 사진 한 장이 검색어에 맞는가.
     * @param favorite 즐겨찾기(★) 표시가 되어 있는지
     */
    fun matches(photo: PhotoInfo, favorite: Boolean): Boolean {
        if (isEmpty) return true
        if (onlyVideos && !photo.isVideo) return false
        if (onlyImages && photo.isVideo) return false
        if (onlyFavorites && !favorite) return false
        if (onlyScreenshots && !photo.isScreenshot) return false

        if (years.isNotEmpty() || months.isNotEmpty() || days.isNotEmpty()) {
            val text = dayText(photo.time)
            if (text == null) return false
            if (years.isNotEmpty() && text.year !in years) return false
            if (months.isNotEmpty() && text.month !in months) return false
            if (days.isNotEmpty() && text.day !in days) return false
        }

        for (term in terms) {
            val hit = photo.name.contains(term, true) ||
                photo.bucket.contains(term, true) ||
                photo.relPath.contains(term, true)
            if (!hit) return false
        }
        return true
    }

    /** 사람이 읽는 요약(검색 줄 아래 안내). */
    fun summaryText(): String {
        val parts = ArrayList<String>()
        if (days.isNotEmpty()) parts.add(days.joinToString(", "))
        if (years.isNotEmpty()) parts.add(years.joinToString(", ") + "년")
        if (months.isNotEmpty()) parts.add(months.joinToString(", ") + "월")
        if (onlyVideos) parts.add("동영상")
        if (onlyImages) parts.add("사진")
        if (onlyFavorites) parts.add("즐겨찾기")
        if (onlyScreenshots) parts.add("스크린샷")
        if (terms.isNotEmpty()) parts.add("'" + terms.joinToString(" ") + "'")
        return parts.joinToString(" · ")
    }

    private data class DayText(val year: Int, val month: Int, val day: String)

    private fun dayText(millis: Long): DayText? {
        if (millis <= 0) return null
        val f = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
        f.timeZone = MediaGrouping.KST
        val s = f.format(Date(millis))
        if (s.length != 8) return null
        return DayText(s.substring(0, 4).toInt(), s.substring(4, 6).toInt(), s)
    }

    companion object {
        private val TYPE_VIDEO = setOf("동영상", "영상", "비디오", "video", "videos", "mov", "mp4")
        private val TYPE_FAVORITE = setOf("즐겨찾기", "즐겨찾기★", "중요", "★", "favorite", "favorites", "favourite")
        private val TYPE_SCREENSHOT = setOf("스크린샷", "screenshot", "screenshots", "캡처")
        private val TYPE_IMAGE = setOf("사진", "이미지", "photo", "photos", "image", "images")

        private val FULL_DATE = Regex("^(\\d{4})[-./년](\\d{1,2})[-./월](\\d{1,2})일?$")
        private val YEAR_MONTH = Regex("^(\\d{4})[-./년](\\d{1,2})월?$")
        private val YEAR = Regex("^(\\d{4})년?$")
        private val MONTH = Regex("^(\\d{1,2})월$")
    }
}
