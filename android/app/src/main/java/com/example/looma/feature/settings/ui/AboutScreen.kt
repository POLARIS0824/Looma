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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.theme.LoomaTheme

internal const val ProjectUrl = "https://github.com/POLARIS0824/HUST-Software-Engineering-Project"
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
        iconRes = R.drawable.ic_info,
        title = stringResource(R.string.about_title),
        subtitle = stringResource(R.string.about_tagline),
        modifier = modifier,
        topBar = { scrollBehavior ->
            TopAppBar(
                title = { Text(stringResource(R.string.settings_section_about)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.nav_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        actions = {
            FeatureAction(
                text = stringResource(R.string.about_github_action),
                onClick = { uriHandler.openUri(ProjectUrl) },
                iconRes = R.drawable.ic_editor_link,
            )
        },
    ) {
        FeatureStatusCard(
            status = FeatureStatus(
                label = stringResource(R.string.about_version),
                title = stringResource(R.string.app_name),
                detail = versionName,
            ),
        )
        Spacer(Modifier.height(32.dp))
        Column(Modifier.fillMaxWidth()) {
            SectionHeader(title = stringResource(R.string.about_section_project))
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                AboutLink(
                    index = 0,
                    iconRes = R.drawable.ic_editor_code,
                    title = stringResource(R.string.about_source),
                    description = ProjectUrl.removePrefix("https://"),
                    onClick = { uriHandler.openUri(ProjectUrl) },
                )
                AboutLink(
                    index = 1,
                    iconRes = R.drawable.ic_warning,
                    title = stringResource(R.string.about_issues),
                    description = stringResource(R.string.about_issues_desc),
                    onClick = { uriHandler.openUri(IssuesUrl) },
                )
                AboutLink(
                    index = 2,
                    iconRes = R.drawable.ic_note,
                    title = stringResource(R.string.about_license),
                    description = stringResource(R.string.about_license_desc),
                    onClick = { uriHandler.openUri(LicenseUrl) },
                )
            }
        }
    }
}

@Composable
private fun AboutLink(
    index: Int,
    iconRes: Int,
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
