package com.example.chzzkvod.core

/**
 * 외부 라이브러리 없이 쓰는 아주 작은 JSON 파서.
 * 결과 타입: Map<String, Any?>, List<Any?>, String, Long, Double, Boolean, null
 */
object MiniJson {

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val v = p.readValue()
        p.skipWs()
        if (!p.atEnd()) p.fail("JSON 뒤에 불필요한 문자가 있습니다")
        return v
    }

    private class Parser(private val s: String) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun fail(msg: String): Nothing = throw IllegalArgumentException("$msg (위치 $pos)")

        fun skipWs() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
            }
        }

        fun readValue(): Any? {
            skipWs()
            if (atEnd()) fail("값이 필요합니다")
            val c = s[pos]
            return when {
                c == '{' -> readObject()
                c == '[' -> readArray()
                c == '"' -> readString()
                c == 't' -> literal("true", true)
                c == 'f' -> literal("false", false)
                c == 'n' -> literal("null", null)
                c == '-' || c in '0'..'9' -> readNumber()
                else -> fail("예상치 못한 문자 '$c'")
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!s.startsWith(word, pos)) fail("'$word' 가 필요합니다")
            pos += word.length
            return value
        }

        private fun readObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // '{'
            skipWs()
            if (!atEnd() && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (atEnd() || s[pos] != '"') fail("키(문자열)가 필요합니다")
                val key = readString()
                skipWs()
                if (atEnd() || s[pos] != ':') fail("':' 가 필요합니다")
                pos++
                map[key] = readValue()
                skipWs()
                if (atEnd()) fail("객체가 끝나지 않았습니다")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> fail("',' 또는 '}' 가 필요합니다")
                }
            }
        }

        private fun readArray(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++ // '['
            skipWs()
            if (!atEnd() && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(readValue())
                skipWs()
                if (atEnd()) fail("배열이 끝나지 않았습니다")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> fail("',' 또는 ']' 가 필요합니다")
                }
            }
        }

        private fun readString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) fail("문자열이 끝나지 않았습니다")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) fail("잘못된 이스케이프")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) fail("잘못된 \\u 이스케이프")
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: fail("잘못된 \\u 이스케이프")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("알 수 없는 이스케이프 '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun readNumber(): Any {
            val start = pos
            var isFloat = false
            while (pos < s.length) {
                val c = s[pos]
                if (c == '.' || c == 'e' || c == 'E') {
                    isFloat = true
                    pos++
                } else if (c == '-' || c == '+' || c in '0'..'9') {
                    pos++
                } else {
                    break
                }
            }
            val text = s.substring(start, pos)
            if (!isFloat) {
                text.toLongOrNull()?.let { return it }
            }
            return text.toDoubleOrNull() ?: fail("잘못된 숫자 '$text'")
        }
    }
}

typealias JObj = Map<String, Any?>

@Suppress("UNCHECKED_CAST")
fun Any?.asObj(): JObj? = this as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
fun Any?.asArr(): List<Any?>? = this as? List<Any?>

fun JObj.str(key: String): String? = when (val v = this[key]) {
    is String -> v
    is Long, is Double, is Boolean -> v.toString()
    else -> null
}

fun JObj.long(key: String): Long? = when (val v = this[key]) {
    is Long -> v
    is Double -> v.toLong()
    is String -> v.toLongOrNull()
    else -> null
}

fun JObj.int(key: String): Int? = long(key)?.toInt()

fun JObj.bool(key: String): Boolean? = when (val v = this[key]) {
    is Boolean -> v
    is String -> v.equals("true", ignoreCase = true)
    else -> null
}

fun JObj.obj(key: String): JObj? = this[key].asObj()

fun JObj.arr(key: String): List<Any?>? = this[key].asArr()
