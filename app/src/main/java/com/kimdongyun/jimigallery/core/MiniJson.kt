package com.kimdongyun.jimigallery.core

/**
 * 아주 작은 JSON 파서/작성기.
 * Android 프레임워크의 org.json 은 JVM 단위 테스트에서 쓸 수 없어, 앱과 테스트가 같은 코드를 쓰도록 직접 둔다.
 * 지원: object, array, string, number(Long/Double), true/false, null.
 */
object MiniJson {

    class JsonError(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = P(text)
        p.skipWs()
        val v = p.value()
        p.skipWs()
        if (p.i < p.text.length) throw JsonError("trailing data at ${p.i}")
        return v
    }

    @Suppress("UNCHECKED_CAST")
    fun obj(text: String): Map<String, Any?>? = parse(text) as? Map<String, Any?>

    fun write(value: Any?): String {
        val sb = StringBuilder()
        writeTo(sb, value)
        return sb.toString()
    }

    private fun writeTo(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> writeString(sb, value)
            is Boolean -> sb.append(value.toString())
            is Int, is Long -> sb.append(value.toString())
            is Double -> {
                if (value == Math.floor(value) && !value.isInfinite() && Math.abs(value) < 1e15) {
                    sb.append(value.toLong().toString())
                } else {
                    sb.append(value.toString())
                }
            }
            is Float -> writeTo(sb, value.toDouble())
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    writeTo(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (v in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeTo(sb, v)
                }
                sb.append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }

    private class P(val text: String) {
        var i = 0

        fun skipWs() {
            while (i < text.length && text[i].isWhitespace()) i++
        }

        fun value(): Any? {
            skipWs()
            if (i >= text.length) throw JsonError("unexpected end")
            return when (val c = text[i]) {
                '{' -> objectValue()
                '[' -> arrayValue()
                '"' -> stringValue()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) numberValue() else throw JsonError("unexpected '$c' at $i")
            }
        }

        fun literal(word: String, v: Any?): Any? {
            if (!text.startsWith(word, i)) throw JsonError("bad literal at $i")
            i += word.length
            return v
        }

        fun objectValue(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            i++ // {
            skipWs()
            if (i < text.length && text[i] == '}') { i++; return map }
            while (true) {
                skipWs()
                if (i >= text.length || text[i] != '"') throw JsonError("key expected at $i")
                val key = stringValue()
                skipWs()
                if (i >= text.length || text[i] != ':') throw JsonError("':' expected at $i")
                i++
                map[key] = value()
                skipWs()
                if (i >= text.length) throw JsonError("unterminated object")
                when (text[i]) {
                    ',' -> i++
                    '}' -> { i++; return map }
                    else -> throw JsonError("bad object at $i")
                }
            }
        }

        fun arrayValue(): List<Any?> {
            val list = ArrayList<Any?>()
            i++ // [
            skipWs()
            if (i < text.length && text[i] == ']') { i++; return list }
            while (true) {
                list.add(value())
                skipWs()
                if (i >= text.length) throw JsonError("unterminated array")
                when (text[i]) {
                    ',' -> i++
                    ']' -> { i++; return list }
                    else -> throw JsonError("bad array at $i")
                }
            }
        }

        fun stringValue(): String {
            if (text[i] != '"') throw JsonError("string expected at $i")
            i++
            val sb = StringBuilder()
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '"' -> { i++; return sb.toString() }
                    c == '\\' -> {
                        i++
                        if (i >= text.length) throw JsonError("bad escape")
                        when (val e = text[i]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 >= text.length) throw JsonError("bad unicode escape")
                                val hex = text.substring(i + 1, i + 5)
                                sb.append(hex.toInt(16).toChar())
                                i += 4
                            }
                            else -> throw JsonError("bad escape '$e'")
                        }
                        i++
                    }
                    else -> { sb.append(c); i++ }
                }
            }
            throw JsonError("unterminated string")
        }

        fun numberValue(): Any {
            val start = i
            if (i < text.length && text[i] == '-') i++
            while (i < text.length && text[i].isDigit()) i++
            var isDouble = false
            if (i < text.length && text[i] == '.') {
                isDouble = true
                i++
                while (i < text.length && text[i].isDigit()) i++
            }
            if (i < text.length && (text[i] == 'e' || text[i] == 'E')) {
                isDouble = true
                i++
                if (i < text.length && (text[i] == '+' || text[i] == '-')) i++
                while (i < text.length && text[i].isDigit()) i++
            }
            val s = text.substring(start, i)
            return if (isDouble) s.toDouble() else s.toLongOrNull() ?: s.toDouble()
        }
    }
}
