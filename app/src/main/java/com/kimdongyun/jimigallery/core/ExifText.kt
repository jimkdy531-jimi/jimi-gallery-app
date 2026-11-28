package com.kimdongyun.jimigallery.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * EXIF 값을 사람이 읽는 문장으로 바꾸는 순수 함수 모음.
 * 값 읽기는 안드로이드 ExifInterface 가 하고, 여기서는 표시 형식만 다룬다(단위 테스트 가능).
 */
object ExifText {

    /** `1.8` → `f/1.8`, `0/0`·빈 값 → null */
    fun aperture(raw: String?): String? {
        val v = raw?.trim()?.replace("f/", "", ignoreCase = true) ?: return null
        if (v.isEmpty() || v == "0" || v == "0.0" || v == "0/0") return null
        val num = parseNumber(v) ?: return null
        if (num <= 0) return null
        return if (abs(num - num.roundToInt()) < 0.05)
            String.format(Locale.KOREA, "f/%.1f", num)
        else String.format(Locale.KOREA, "f/%s", trimZero(num))
    }

    /** `0.008` 또는 `1/125` → `1/125초` */
    fun exposure(raw: String?): String? {
        val v = raw?.trim() ?: return null
        if (v.isEmpty() || v == "0" || v == "0/0") return null
        val slash = v.indexOf('/')
        if (slash > 0) {
            val a = v.substring(0, slash).trim().toDoubleOrNull() ?: return null
            val b = v.substring(slash + 1).trim().toDoubleOrNull() ?: return null
            if (a <= 0 || b <= 0) return null
            if (a >= b) return String.format(Locale.KOREA, "%.1f초", a / b)
            val denom = (b / a).roundToInt()
            return "1/${denom}초"
        }
        val sec = v.toDoubleOrNull() ?: return null
        if (sec <= 0) return null
        return if (sec >= 1) String.format(Locale.KOREA, "%s초", trimZero(sec))
        else "1/${(1.0 / sec).roundToInt()}초"
    }

    fun iso(raw: String?): String? {
        val v = raw?.trim() ?: return null
        if (v.isEmpty() || v == "0") return null
        val n = v.toIntOrNull() ?: return null
        return "ISO $n"
    }

    fun focalLength(raw: String?): String? {
        val v = raw?.trim()?.removeSuffix("mm")?.trim() ?: return null
        if (v.isEmpty() || v == "0" || v == "0/0") return null
        val n = parseNumber(v) ?: return null
        if (n <= 0) return null
        return String.format(Locale.KOREA, "%s mm", trimZero(n))
    }

    /** 카메라 제조사·모델을 한 줄로. 같은 이름이면 하나만. */
    fun camera(make: String?, model: String?): String? {
        val a = make?.trim().orEmpty()
        val b = model?.trim().orEmpty()
        return when {
            a.isEmpty() && b.isEmpty() -> null
            a.isEmpty() -> b
            b.isEmpty() || b.startsWith(a, true) -> b
            else -> "$a $b"
        }
    }

    /** 위·경도 → `37.6497, 126.8866` */
    fun gps(lat: Double?, lon: Double?): String? {
        if (lat == null || lon == null) return null
        if (abs(lat) < 0.000001 && abs(lon) < 0.000001) return null
        return String.format(Locale.KOREA, "%.6f, %.6f", lat, lon)
    }

    /** EXIF 의 DMS(도/분/초) 문자열 3개를 십진수로. */
    fun dmsToDecimal(degrees: Double, minutes: Double, seconds: Double, southOrWest: Boolean): Double {
        val v = degrees + minutes / 60.0 + seconds / 3600.0
        return if (southOrWest) -v else v
    }

    fun resolution(width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        val mp = (width.toLong() * height.toLong()) / 1_000_000.0
        return if (mp >= 1) String.format(Locale.KOREA, "%d × %d (%s MP)", width, height, trimZero(mp))
        else String.format(Locale.KOREA, "%d × %d", width, height)
    }

    /** 동영상 길이 `1:05` / `1:01:05` */
    fun duration(millis: Long): String? {
        if (millis <= 0) return null
        val total = millis / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.KOREA, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.KOREA, "%d:%02d", m, s)
    }

    /** 12.0 → `12`, 12.50 → `12.5` */
    fun trimZero(v: Double): String {
        val r = (v * 100).roundToInt() / 100.0
        return if (r == r.toInt().toDouble()) r.toInt().toString() else r.toString()
    }

    private fun parseNumber(v: String): Double? {
        val slash = v.indexOf('/')
        if (slash > 0) {
            val a = v.substring(0, slash).trim().toDoubleOrNull() ?: return null
            val b = v.substring(slash + 1).trim().toDoubleOrNull() ?: return null
            if (b == 0.0) return null
            return a / b
        }
        return v.toDoubleOrNull()
    }
}
