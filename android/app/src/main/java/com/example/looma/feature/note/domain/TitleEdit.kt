package com.example.looma.feature.note.domain

data class TitleEdit(val renameTo: String?, val restoreFileName: Boolean)

/**
 * 决定用户在标题栏失焦或按完成时，应该重命名文件、把空标题恢复成原文件名，还是什么都不做
 */
fun titleEditFor(draft: String, fileName: String): TitleEdit {
    val name = draft.trim()
    // 去空白后为空 -> 恢复成原来文件名
    if (name.isEmpty()) return TitleEdit(renameTo = null, restoreFileName = true)
    if (name == fileName) return TitleEdit(renameTo = null, restoreFileName = false)
    return TitleEdit(renameTo = name, restoreFileName = false)
}
