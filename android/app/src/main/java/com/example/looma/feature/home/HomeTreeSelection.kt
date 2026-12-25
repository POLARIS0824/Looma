package com.example.looma.feature.home

internal fun HomeSelection.keepAlive(tree: HomeTree): HomeSelection = when (this) {
    HomeSelection.None -> this
    is HomeSelection.Notes -> HomeSelection.Notes.of(
        ids = ids.filterTo(mutableSetOf()) { it in tree.ids },
        anchor = anchor,
    )
    is HomeSelection.Folder -> if (tree.contains(folder.path)) this else HomeSelection.None
}
