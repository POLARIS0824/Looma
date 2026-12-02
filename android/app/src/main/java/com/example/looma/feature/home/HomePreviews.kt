package com.example.looma.feature.home

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteListing
import com.example.looma.core.index.NoteSort
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.VaultId
import com.example.looma.core.ui.theme.LoomaTheme
import java.time.Instant

private val PreviewVault = Vault(
    id = VaultId("preview-vault"),
    rootPath = "/storage/emulated/0/Documents/Looma",
)

private fun previewState(
    isGridMode: Boolean = true,
    notes: List<NoteEntry> = previewNotes(),
    path: FolderPath = FolderPath.Root,
    selection: HomeSelection = HomeSelection.None,
): HomeUiState {
    val folders = if (notes.isEmpty()) {
        emptyList()
    } else {
        listOf(
            VaultFolder(PreviewVault.id, FolderPath("笔记")),
            VaultFolder(PreviewVault.id, FolderPath("档案")),
            VaultFolder(PreviewVault.id, FolderPath("档案/项目周报")),
        )
    }
    val listing = NoteListing(
        vault = PreviewVault,
        items = notes,
        folders = folders,
        unreadableCount = 0,
        complete = true,
        version = 1L,
    )
    val tree = HomeTree.build(listing)
    return HomeUiState(
        vault = PreviewVault,
        files = tree.files(path, NoteSort.LAST_MODIFIED),
        isGridMode = isGridMode,
        sort = NoteSort.LAST_MODIFIED,
        isLoading = false,
        selection = selection,
        selectedNotes = if (selection is HomeSelection.Notes) {
            notes.filter { it.id in selection.ids }
        } else {
            emptyList()
        },
    )
}

private fun previewNotes(): List<NoteEntry> {
    fun note(
        name: String,
        title: String,
        snippet: String,
        path: String = "$name.md",
        tags: Set<String> = emptySet(),
    ) = NoteEntry(
        id = NoteId(PreviewVault.id, NotePath(path)),
        title = title,
        modifiedAt = Instant.parse("2026-10-31T12:00:00Z"),
        tags = tags,
        coverPath = null,
        markdownSnippet = snippet,
    )
    return listOf(
        note("test", "测试", "现在看看怎么样 这个 UI"),
        note(
            "transport",
            "Transport Layer",
            "TCP 面向连接的协议。传输数据之前，先建立连接，提供可靠、有序的字节流。",
            path = "笔记/Transport Layer.md",
        ),
        note(
            "git",
            "Git 忽略清单",
            "- [ ] .claude\n- [ ] .idea\n- [x] tests/",
        ),
        note(
            "java",
            "Java 集合删除元素笔记",
            "Java 集合删除元素笔记\n1. 核心原则：使用迭代器 Iterator\n\n在遍历集合时，需要注意安全删除元素",
            tags = setOf("Java"),
        ),
        note(
            "markdown",
            "Markdown 写作",
            "这是一个 Obsidian 风格的本地 Markdown 笔记",
            tags = setOf("笔记"),
        ),
    )
}

@Preview(name = "首页 · 网格", showBackground = true, widthDp = 393, heightDp = 820)
@Composable
private fun HomeGridPreview() {
    LoomaTheme(dynamicColor = false) {
        HomeScreen(state = previewState(), actions = HomeActions())
    }
}

@Preview(
    name = "首页 · 列表 · 深色",
    showBackground = true,
    widthDp = 393,
    heightDp = 820,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun HomeListDarkPreview() {
    LoomaTheme(darkTheme = true, dynamicColor = false) {
        HomeScreen(state = previewState(isGridMode = false), actions = HomeActions())
    }
}

@Preview(name = "首页 · 空", showBackground = true, widthDp = 393, heightDp = 820)
@Composable
private fun HomeEmptyPreview() {
    LoomaTheme(dynamicColor = false) {
        HomeScreen(state = previewState(notes = emptyList()), actions = HomeActions())
    }
}

@Preview(name = "首页 · 文件夹内", showBackground = true, widthDp = 393, heightDp = 820)
@Composable
private fun HomeFolderPreview() {
    LoomaTheme(dynamicColor = false) {
        HomeScreen(
            state = previewState(path = FolderPath("笔记")),
            actions = HomeActions(),
        )
    }
}

@Preview(name = "首页 · 选择模式", showBackground = true, widthDp = 393, heightDp = 820)
@Composable
private fun HomeSelectionPreview() {
    val notes = previewNotes()
    LoomaTheme(dynamicColor = false) {
        HomeScreen(
            state = previewState(
                selection = HomeSelection.Notes(notes.take(2).map { it.id }.toSet()),
            ),
            actions = HomeActions(),
        )
    }
}
