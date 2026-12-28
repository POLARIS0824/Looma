package com.example.looma.core.note

enum class LineEnding {
    LF,
    CRLF,
}

fun detectLineEnding(raw: String): LineEnding =
    if ("\r\n" in raw) LineEnding.CRLF else LineEnding.LF

fun normalizeLineEndings(text: String): String {
    if ('\r' !in text) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        if (ch == '\r') {
            out.append('\n')
            if (i + 1 < text.length && text[i + 1] == '\n') i++
        } else {
            out.append(ch)
        }
        i++
    }
    return out.toString()
}

fun encodeLineEndings(text: String, lineEnding: LineEnding): String {
    val normalized = normalizeLineEndings(text)
    if (lineEnding == LineEnding.LF || '\n' !in normalized) return normalized
    return normalized.replace("\n", "\r\n")
}
