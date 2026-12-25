package com.example.looma.core.ui.navigation

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.example.looma.core.ui.theme.LoomaTheme
import org.junit.Rule
import org.junit.Test

class ListDetailSceneStrategyDesktopTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun expandedWidthRendersListAndDetailSideBySide() {
        val entries = listOf(
            NavEntry<String>(
                key = "list",
                metadata = ListDetailSceneStrategy.listPane(),
            ) {
                Text("List Pane Content")
            },
            NavEntry<String>(
                key = "detail",
                metadata = ListDetailSceneStrategy.detailPane(),
            ) {
                Text("Detail Pane Content")
            },
        )

        composeRule.setContent {
            LoomaTheme {
                NavDisplay(
                    entries = entries,
                    sceneStrategies = listOf(
                        ListDetailSceneStrategy(isExpanded = true),
                        SinglePaneSceneStrategy(),
                    ),
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText("List Pane Content").assertIsDisplayed()
        composeRule.onNodeWithText("Detail Pane Content").assertIsDisplayed()
    }

    @Test
    fun compactWidthFallsBackToSinglePaneDetail() {
        val entries = listOf(
            NavEntry<String>(
                key = "list",
                metadata = ListDetailSceneStrategy.listPane(),
            ) {
                Text("List Pane Content")
            },
            NavEntry<String>(
                key = "detail",
                metadata = ListDetailSceneStrategy.detailPane(),
            ) {
                Text("Detail Pane Content")
            },
        )

        composeRule.setContent {
            LoomaTheme {
                NavDisplay(
                    entries = entries,
                    sceneStrategies = listOf(
                        ListDetailSceneStrategy(isExpanded = false),
                        SinglePaneSceneStrategy(),
                    ),
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText("Detail Pane Content").assertIsDisplayed()
        composeRule.onNodeWithText("List Pane Content").assertDoesNotExist()
    }
}
