package com.example.looma.core.model.wiki

import com.example.looma.core.model.NotePath
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 负责把 Markdown 里的相对笔记链接（如 [foo](../bar.md#h1)）解析成 vault 内的 NotePath
 */
internal object LocalNoteLink {
    fun resolve(source: NotePath, destination: String): NotePath? {
        if (
            source.relativePath.startsWith('/') ||
            source.relativePath.startsWith('\\') ||
            ':' in source.relativePath
        ) {
            return null
        }
        val raw = destination.substringBefore('#')
        val decoded = try {
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            return null
        }.replace('\\', '/')
        if (
            !decoded.endsWith(".md", true) ||
            decoded.startsWith('/') ||
            ':' in decoded ||
            '\u0000' in decoded
        ) {
            return null
        }
        val path = runCatching {
            val parent = Paths.get(source.relativePath).parent ?: Paths.get("")
            parent.resolve(decoded).normalize()
        }.getOrNull() ?: return null
        if (path.isAbsolute || path.root != null || path.startsWith("..")) return null
        return NotePath(path.joinToString("/"))
    }

    fun relativeLink(source: NotePath, target: NotePath): String {
        val parent = Paths.get(source.relativePath).parent ?: Paths.get("")
        return encode(parent.relativize(Paths.get(target.relativePath)))
    }

    private fun encode(path: Path): String = path.joinToString("/") {
        URLEncoder.encode(it.toString(), "UTF-8").replace("+", "%20")
    }
}