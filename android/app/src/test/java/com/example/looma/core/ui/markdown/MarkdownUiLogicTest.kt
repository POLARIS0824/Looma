package com.example.looma.core.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.looma.core.markdown.LoomaMarkdownFlavour
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownUiLogicTest {
    @Test
    fun planDocumentBlocksHidesStandaloneImagesInPreviewAndComputesSpacing() {
        val source = "# Title\n\n![](assets/pic.png)\n\nBody paragraph"
        val tree = MarkdownParser(LoomaMarkdownFlavour).buildMarkdownTreeFromString(source)

        val previewBlocks = planDocumentBlocks(
            children = tree.children,
            layout = MarkdownLayoutPresets.forDensity(MarkdownDensity.Compact),
            showImages = false,
        )
        val visiblePreview = previewBlocks.filter { it.visible }
        assertEquals(listOf(MarkdownBlockKind.H1, MarkdownBlockKind.Paragraph), visiblePreview.map { it.kind })
        assertEquals(0.dp, visiblePreview[0].topSpacing)
        assertEquals(MarkdownLayoutPresets.Compact.spacing.afterH1, visiblePreview[1].topSpacing)

        val readerBlocks = planDocumentBlocks(
            children = tree.children,
            layout = MarkdownLayoutPresets.forDensity(MarkdownDensity.Comfortable),
            showImages = true,
        )
        val visibleReader = readerBlocks.filter { it.visible }
        assertEquals(
            listOf(MarkdownBlockKind.H1, MarkdownBlockKind.Image, MarkdownBlockKind.Paragraph),
            visibleReader.map { it.kind },
        )
        assertEquals(MarkdownLayoutPresets.Comfortable.spacing.afterH1, visibleReader[1].topSpacing)
        assertEquals(MarkdownLayoutPresets.Comfortable.spacing.containerSpacing, visibleReader[2].topSpacing)
    }

    @Test
    fun withWikiLinksStylesResolvedAndMissingLinksWhileSkippingInlineCode() {
        val codeBg = Color(0xFFEEEEEE)
        val resolvedStyle = SpanStyle(color = Color.Blue)
        val missingStyle = SpanStyle(color = Color.Gray)
        val input = buildAnnotatedString {
            append("See [[Existing]] and [[Missing]] and ")
            withStyle(SpanStyle(background = codeBg)) {
                append("[[Ignored]]")
            }
        }

        val result = input.withWikiLinks(
            codeBackground = codeBg,
            isResolved = { it == "Existing" },
            onClick = {},
            resolvedStyle = resolvedStyle,
            missingStyle = missingStyle,
        )

        val links = result.getLinkAnnotations(0, result.length)
        assertEquals(2, links.size)
        val tags = links.map { (it.item as LinkAnnotation.Clickable).tag }
        assertTrue(tags.any { it.startsWith("wiki:Existing:") })
        assertTrue(tags.any { it.startsWith("wiki:Missing:") })
        assertFalse(tags.any { it.contains("Ignored") })

        val existingLink = links.first { (it.item as LinkAnnotation.Clickable).tag.startsWith("wiki:Existing:") }
        val missingLink = links.first { (it.item as LinkAnnotation.Clickable).tag.startsWith("wiki:Missing:") }
        assertEquals(resolvedStyle, (existingLink.item as LinkAnnotation.Clickable).styles?.style)
        assertEquals(missingStyle, (missingLink.item as LinkAnnotation.Clickable).styles?.style)
    }
}
