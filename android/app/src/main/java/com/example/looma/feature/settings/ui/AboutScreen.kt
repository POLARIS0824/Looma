package com.example.looma.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.about_github_action
import com.example.looma.shared.resources.about_issues
import com.example.looma.shared.resources.about_issues_desc
import com.example.looma.shared.resources.about_license
import com.example.looma.shared.resources.about_license_desc
import com.example.looma.shared.resources.about_section_project
import com.example.looma.shared.resources.about_source
import com.example.looma.shared.resources.about_tagline
import com.example.looma.shared.resources.about_title
import com.example.looma.shared.resources.about_version
import com.example.looma.shared.resources.app_name
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_editor_code
import com.example.looma.shared.resources.ic_editor_link
import com.example.looma.shared.resources.ic_info
import com.example.looma.shared.resources.ic_note
import com.example.looma.shared.resources.ic_warning
import com.example.looma.shared.resources.nav_back
import com.example.looma.shared.resources.settings_section_about
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.theme.LoomaTheme

internal const val ProjectUrl = "https://github.com/POLARIS0824/Looma"
private const val IssuesUrl = "$ProjectUrl/issues"
private const val LicenseUrl = "$ProjectUrl/blob/main/LICENSE"

@Composable
fun AboutRoute(onNavigateUp: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    AboutScreen(versionName = versionName, onNavigateUp = onNavigateUp, modifier = modifier)
}

@Composable
internal fun AboutScreen(
    versionName: String,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    FeaturePage(
        iconRes = Res.drawable.ic_info,
        title = stringResource(Res.string.about_title),
        subtitle = stringResource(Res.string.about_tagline),
        modifier = modifier,
        topBar = { scrollBehavior ->
            TopAppBar(
                title = { Text(stringResource(Res.string.settings_section_about)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_arrow_back),
                            contentDescription = stringResource(Res.string.nav_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        actions = {
            FeatureAction(
                text = stringResource(Res.string.about_github_action),
                onClick = { uriHandler.openUri(ProjectUrl) },
                iconRes = Res.drawable.ic_editor_link,
            )
        },
    ) {
        FeatureStatusCard(
            status = FeatureStatus(
                label = stringResource(Res.string.about_version),
                title = stringResource(Res.string.app_name),
                detail = versionName,
            ),
        )
        Spacer(Modifier.height(32.dp))
        Column(Modifier.fillMaxWidth()) {
            SectionHeader(title = stringResource(Res.string.about_section_project))
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                AboutLink(
                    index = 0,
                    iconRes = Res.drawable.ic_editor_code,
                    title = stringResource(Res.string.about_source),
                    description = ProjectUrl.removePrefix("https://"),
                    onClick = { uriHandler.openUri(ProjectUrl) },
                )
                AboutLink(
                    index = 1,
                    iconRes = Res.drawable.ic_warning,
                    title = stringResource(Res.string.about_issues),
                    description = stringResource(Res.string.about_issues_desc),
                    onClick = { uriHandler.openUri(IssuesUrl) },
                )
                AboutLink(
                    index = 2,
                    iconRes = Res.drawable.ic_note,
                    title = stringResource(Res.string.about_license),
                    description = stringResource(Res.string.about_license_desc),
                    onClick = { uriHandler.openUri(LicenseUrl) },
                )
            }
        }
    }
}

@Composable
private fun AboutLink(
    index: Int,
    iconRes: DrawableResource,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, 3),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
        leadingContent = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
            )
        },
        supportingContent = { Text(description) },
    ) {
        Text(title)
    }
}

@Preview(showBackground = true)
@Composable
private fun AboutScreenPreview() {
    LoomaTheme(dynamicColor = false) {
        AboutScreen(
            versionName = "0.2.0",
            onNavigateUp = {},
        )
    }
}
