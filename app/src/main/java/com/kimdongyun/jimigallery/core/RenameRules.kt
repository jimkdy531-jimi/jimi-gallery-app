package com.kimdongyun.jimigallery.core

import java.util.Locale

/**
 * 파일 이름 규칙 — v2.2.0 (이름 바꾸기·여러 장에 번호 붙이기).
 *
 * MediaStore 의 DISPLAY_NAME 은 확장자를 포함한다. 사용자는 확장자를 빼고 입력하므로
 * 원래 확장자를 그대로 붙여 준다. 쓸 수 없는 글자는 '_' 로 바꾼다.
 */
object RenameRules {

    private val RESERVED = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    /** 쓸 수 없는 글자·앞뒤 공백·마지막 점을 정리한다. */
    fun sanitize(raw: String): String {
        val cleaned = raw.map { if (RESERVED.contains(it)) '_' else it }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.')
        return cleaned.take(100)
    }

    /** `이름.jpg` → (`이름`, `.jpg`). 확장자가 없으면 빈 문자열. */
    fun split(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) {
            name.substring(0, dot) to name.substring(dot)
        } else {
            name to ""
        }
    }

    /** 확장자를 유지한 새 이름. */
    fun withExtension(base: String, ext: String): String {
        val b = sanitize(base)
        val safeBase = b.ifBlank { "사진" }
        return safeBase + ext
    }

    /** 여러 장을 한 번에 바꿀 때 붙는 번호(001, 002 …). */
    fun sequenceSuffix(index: Int, total: Int, baseName: String): String {
        val digits = when {
            total >= 1000 -> 4
            total >= 100 -> 3
            total >= 10 -> 3
            else -> 2
        }
        return String.format(Locale.ROOT, "_%0${digits}d", index)
    }

    /** 여러 장 이름 바꾸기 결과 목록 — 같은 이름이 겹치면 뒤에 번호를 붙인다. */
    fun batchNames(base: String, names: List<String>, extFallback: String = ".jpg"): List<String> {
        val out = ArrayList<String>(names.size)
        val used = HashSet<String>(names.size * 2)
        for ((i, old) in names.withIndex()) {
            val ext = split(old).second.ifBlank { extFallback }
            var candidate = withExtension(base + sequenceSuffix(i + 1, names.size, base), ext)
            var n = 2
            while (!used.add(candidate.lowercase(Locale.ROOT))) {
                candidate = withExtension(
                    base + sequenceSuffix(i + 1, names.size, base) + "_$n", ext
                )
                n++
            }
            out.add(candidate)
        }
        return out
    }

    /** 앨범(폴더) 이름 규칙 — MediaStore RELATIVE_PATH 의 마지막 칸. */
    fun albumName(raw: String): String = sanitize(raw).take(60).ifBlank { "새 앨범" }

    fun isSameName(a: String, b: String): Boolean = a.trim().equals(b.trim(), ignoreCase = true)
}
