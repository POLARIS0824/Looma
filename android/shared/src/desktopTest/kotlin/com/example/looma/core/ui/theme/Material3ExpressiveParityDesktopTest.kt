package com.example.looma.core.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class Material3ExpressiveParityDesktopTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun material3ExpressiveApisCompileAndRenderOnDesktopJvm() {
        var motionSchemePresent = false

        composeRule.setContent {
            LoomaTheme {
                motionSchemePresent = MaterialTheme.motionScheme != null
                Column {
                    Text(
                        text = "Emphasized Heading",
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                    SegmentedListItem(
                        onClick = {},
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                        colors = ListItemDefaults.segmentedColors(),
                        content = { Text("Segmented Item") },
                    )
                    Button(
                        onClick = {},
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text("Expressive Button")
                    }
                    IconButton(
                        onClick = {},
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Text("I")
                    }
                    FilterChip(
                        selected = true,
                        onClick = {},
                        label = { Text("Chip") },
                        shape = FilterChipDefaults.shape,
                    )
                    OutlinedTextField(
                        state = rememberTextFieldState("Hello"),
                        shape = OutlinedTextFieldDefaults.roundedShape,
                        labelPosition = TextFieldLabelPosition.Above(),
                    )
                    WideNavigationRail {
                        WideNavigationRailItem(
                            railExpanded = false,
                            selected = true,
                            onClick = {},
                            icon = { Text("N") },
                            label = { Text("Notes") },
                        )
                    }
                    LoadingIndicator()
                }
            }
        }

        composeRule.onNodeWithText("Emphasized Heading").assertIsDisplayed()
        composeRule.onNodeWithText("Segmented Item").assertIsDisplayed()
        composeRule.onNodeWithText("Expressive Button").assertIsDisplayed()
        composeRule.onNodeWithText("Notes").assertIsDisplayed()
        assertNotNull(motionSchemePresent)
    }
}
