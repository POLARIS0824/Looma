@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.looma.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp

@Composable
fun searchBarColors(progress: Float = 0f) = SearchBarDefaults.colors(
    containerColor = lerp(LoomaTokens.colors.searchField, LoomaTokens.colors.page, progress.coerceIn(0f, 1f)),
    dividerColor = MaterialTheme.colorScheme.outlineVariant,
    inputFieldColors = searchInputFieldColors(),
)

@Composable
fun searchInputFieldColors() = SearchBarDefaults.inputFieldColors(
    focusedContainerColor = LoomaTokens.colors.searchField,
    unfocusedContainerColor = LoomaTokens.colors.searchField,
    disabledContainerColor = LoomaTokens.colors.searchField,
)
