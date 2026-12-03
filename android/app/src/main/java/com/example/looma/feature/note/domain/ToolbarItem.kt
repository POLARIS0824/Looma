package com.example.looma.feature.note.domain

/**
 * 作为工具栏按钮的全集定义，
 * 把每个按钮的枚举项和持久化用的稳定字符串 id（如 "bold"、"h1"）绑定在一起
 */
enum class ToolbarItem(val id: String, val isAvailable: Boolean = true) {
    Undo("undo"),
    Redo("redo"),
    WikiLink("wikilink"),
    InsertImage("image"),
    InsertFile("file", isAvailable = false),
    Bold("bold"),
    Italic("italic"),
    Strikethrough("strikethrough"),
    Highlight("highlight"),
    Link("link"),
    InlineCode("inline_code"),
    Heading1("h1"),
    Heading2("h2"),
    Heading3("h3"),
    BulletList("bullet_list"),
    NumberedList("numbered_list"),
    Checklist("checklist"),
    Quote("quote"),
    CodeBlock("code_block"),
    Table("table"),
    Divider("divider");

    companion object {
        val DEFAULT_ORDER = entries.toList()
        fun fromId(id: String): ToolbarItem? = entries.firstOrNull { it.id == id }
    }
}
