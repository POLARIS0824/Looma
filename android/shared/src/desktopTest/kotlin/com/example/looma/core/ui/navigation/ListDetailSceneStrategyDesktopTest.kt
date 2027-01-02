@file:OptIn(ExperimentalTestApi::class)

package com.example.looma.core.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.example.looma.core.ui.theme.LoomaTheme
import org.junit.Assert.assertEquals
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

    @Test
    fun listPaneClampsToMinWidthAt840dp() {
        val entries = taggedEntries()

        composeRule.setContent {
            LoomaTheme {
                Box(modifier = Modifier.size(width = 840.dp, height = 600.dp)) {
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
        }

        composeRule.onNodeWithTag("list_pane").assertWidthIsEqualTo(320.dp)
        composeRule.onNodeWithTag("detail_pane").assertWidthIsEqualTo(519.dp)
    }

    @Test
    fun listPaneScalesWithinBoundsAt1000dp() {
        val entries = taggedEntries()

        composeRule.setContent {
            LoomaTheme {
                Box(modifier = Modifier.size(width = 1000.dp, height = 600.dp)) {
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
        }

        composeRule.onNodeWithTag("list_pane").assertWidthIsEqualTo(360.dp)
        composeRule.onNodeWithTag("detail_pane").assertWidthIsEqualTo(639.dp)
    }

    @Test
    fun listPaneClampsToMaxWidthAt1920dp() = runDesktopComposeUiTest(width = 1920, height = 600) {
        val entries = taggedEntries()

        setContent {
            LoomaTheme {
                Box(modifier = Modifier.fillMaxSize()) {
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
        }

        onNodeWithTag("list_pane").assertWidthIsEqualTo(420.dp)
        onNodeWithTag("detail_pane").assertWidthIsEqualTo(1499.dp)
    }

    @Test
    fun calculateListPaneWidthClampsAcrossDesktopBreakpoints() {
        assertEquals(320.dp, calculateListPaneWidth(840.dp))
        assertEquals(360.dp, calculateListPaneWidth(1000.dp))
        assertEquals(420.dp, calculateListPaneWidth(1200.dp))
        assertEquals(420.dp, calculateListPaneWidth(1920.dp))
        assertEquals(420.dp, calculateListPaneWidth(2560.dp))
        assertEquals(200.dp, calculateListPaneWidth(200.dp))
    }

    private fun taggedEntries(): List<NavEntry<String>> = listOf(
        NavEntry(
            key = "list",
            metadata = ListDetailSceneStrategy.listPane(),
        ) {
            Box(modifier = Modifier.fillMaxSize().testTag("list_pane")) {
                Text("List Pane Content")
            }
        },
        NavEntry(
            key = "detail",
            metadata = ListDetailSceneStrategy.detailPane(),
        ) {
            Box(modifier = Modifier.fillMaxSize().testTag("detail_pane")) {
                Text("Detail Pane Content")
            }
        },
    )
}
