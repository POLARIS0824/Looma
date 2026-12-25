package com.example.looma.feature.imagebed.ui

import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.DrawableResource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_cloud
import com.example.looma.shared.resources.ic_editor_image
import com.example.looma.shared.resources.ic_folder
import com.example.looma.shared.resources.nav_back
import com.example.looma.shared.resources.settings_image_bed
import com.example.looma.shared.resources.settings_image_bed_configure
import com.example.looma.shared.resources.settings_image_bed_configured
import com.example.looma.shared.resources.settings_image_bed_credentials_unavailable
import com.example.looma.shared.resources.settings_image_bed_edit_config
import com.example.looma.shared.resources.settings_image_bed_intro
import com.example.looma.shared.resources.settings_image_bed_intro_title
import com.example.looma.shared.resources.settings_image_bed_not_configured
import com.example.looma.shared.resources.settings_image_bed_options_section
import com.example.looma.shared.resources.settings_image_bed_sheet_title
import com.example.looma.shared.resources.settings_image_bed_storage_section
import com.example.looma.shared.resources.settings_image_compress
import com.example.looma.shared.resources.settings_image_compress_desc
import com.example.looma.shared.resources.settings_image_compress_quality
import com.example.looma.shared.resources.settings_image_convert_webp
import com.example.looma.shared.resources.settings_image_convert_webp_desc
import com.example.looma.shared.resources.settings_image_destination
import com.example.looma.shared.resources.settings_image_destination_bed
import com.example.looma.shared.resources.settings_image_destination_bed_desc
import com.example.looma.shared.resources.settings_image_destination_bed_unavailable
import com.example.looma.shared.resources.settings_image_destination_local
import com.example.looma.shared.resources.settings_image_destination_local_desc
import com.example.looma.shared.resources.settings_image_encode_url
import com.example.looma.shared.resources.settings_image_encode_url_desc
import com.example.looma.shared.resources.settings_image_link_format
import com.example.looma.shared.resources.settings_image_naming_preview
import com.example.looma.shared.resources.settings_image_naming_rule
import com.example.looma.shared.resources.settings_image_overwrite_existing
import com.example.looma.shared.resources.settings_image_overwrite_existing_desc
import com.example.looma.shared.resources.settings_image_url_suffix
import com.example.looma.shared.resources.settings_image_url_suffix_none
import com.example.looma.shared.resources.settings_sync_status_ready
import com.example.looma.shared.resources.settings_sync_status_unavailable
import com.example.looma.shared.resources.settings_sync_test
import com.example.looma.core.ui.components.FeatureAction
import com.example.looma.core.ui.components.FeatureActionStyle
import com.example.looma.core.ui.components.FeaturePage
import com.example.looma.core.ui.components.FeatureStatus
import com.example.looma.core.ui.components.FeatureStatusCard
import com.example.looma.core.ui.components.FeatureStatusTone
import com.example.looma.core.ui.components.SectionHeader
import com.example.looma.core.ui.components.SettingsGroup
import com.example.looma.core.ui.components.SettingsGroupGap
import com.example.looma.core.ui.components.SettingsRow
import com.example.looma.core.ui.components.SettingsSwitchRow
import com.example.looma.core.ui.s3.S3ConnectionTestState
import com.example.looma.core.ui.s3.S3TestFeedback
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.feature.imagebed.domain.ImageBedSettings
import com.example.looma.feature.imagebed.domain.ImageLinkFormat
import com.example.looma.feature.imagebed.domain.ImageLinkFormatter
import com.example.looma.feature.imagebed.domain.ImageNaming
import com.example.looma.feature.imagebed.domain.ImageUploadTarget
import com.example.looma.feature.imagebed.domain.S3ConnectionConfig
import com.example.looma.feature.imagebed.domain.S3ImageBedConfig
import com.example.looma.feature.imagebed.domain.S3UploadOptions

@Composable
fun ImageBedSettingsRoute(
    viewModel: ImageBedSettingsViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showConfigSheet by rememberSaveable { mutableStateOf(false) }
    var showNamingSheet by rememberSaveable { mutableStateOf(false) }
    var showLinkFormatDialog by rememberSaveable { mutableStateOf(false) }
    var showUrlSuffixDialog by rememberSaveable { mutableStateOf(false) }

    ImageBedSettingsScreen(
        uiState = uiState,
        testState = if (showConfigSheet) S3ConnectionTestState.Idle else uiState.testState,
        onSelectTarget = viewModel::setUploadTarget,
        onOpenConfig = {
            viewModel.resetTestState()
            showConfigSheet = true
        },
        onTestConnection = viewModel::testConnection,
        onOpenNaming = { showNamingSheet = true },
        onOpenLinkFormat = { showLinkFormatDialog = true },
        onOpenUrlSuffix = { showUrlSuffixDialog = true },
        onCompressEnabledChange = viewModel::setCompressEnabled,
        onCompressQualityChange = viewModel::setCompressQuality,
        onConvertToWebpChange = viewModel::setConvertToWebp,
        onOverwriteExistingChange = viewModel::setOverwriteExisting,
        onEncodeUrlChange = viewModel::setEncodeUrl,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )

    if (showConfigSheet) {
        ImageBedConfigSheet(
            connection = uiState.settings.s3.connection,
            credentialsUnavailable = uiState.settings.s3CredentialsUnavailable,
            testState = uiState.testState,
            onTestConnection = viewModel::testConnection,
            onResetTestState = viewModel::resetTestState,
            onSave = { connection ->
                viewModel.saveConnection(connection)
                showConfigSheet = false
            },
            onDismiss = {
                viewModel.resetTestState()
                showConfigSheet = false
            },
        )
    }

    if (showNamingSheet) {
        ImageNamingSheet(
            currentTemplate = uiState.settings.s3.options.namingTemplate,
            pathPrefix = uiState.settings.s3.connection.pathPrefix,
            onSave = { template ->
                viewModel.setNamingTemplate(template)
                showNamingSheet = false
            },
            onDismiss = { showNamingSheet = false },
        )
    }

    if (showLinkFormatDialog) {
        LinkFormatDialog(
            currentFormat = uiState.settings.s3.options.linkFormat,
            currentCustomTemplate = uiState.settings.s3.options.customLinkTemplate,
            onSave = { format, customTemplate ->
                viewModel.setLinkFormat(
                    format = format,
                    customTemplate = if (format == ImageLinkFormat.Custom) customTemplate else null,
                )
                showLinkFormatDialog = false
            },
            onDismiss = { showLinkFormatDialog = false },
        )
    }

    if (showUrlSuffixDialog) {
        UrlSuffixDialog(
            currentSuffix = uiState.settings.s3.options.urlSuffix,
            onSave = { suffix ->
                viewModel.setUrlSuffix(suffix)
                showUrlSuffixDialog = false
            },
            onDismiss = { showUrlSuffixDialog = false },
        )
    }
}

@Composable
fun ImageBedSettingsScreen(
    uiState: ImageBedSettingsUiState,
    testState: S3ConnectionTestState,
    onSelectTarget: (ImageUploadTarget) -> Unit,
    onOpenConfig: () -> Unit,
    onTestConnection: (S3ConnectionConfig) -> Unit,
    onOpenNaming: () -> Unit,
    onOpenLinkFormat: () -> Unit,
    onOpenUrlSuffix: () -> Unit,
    onCompressEnabledChange: (Boolean) -> Unit,
    onCompressQualityChange: (Int) -> Unit,
    onConvertToWebpChange: (Boolean) -> Unit,
    onOverwriteExistingChange: (Boolean) -> Unit,
    onEncodeUrlChange: (Boolean) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = uiState.settings
    val connection = settings.s3.connection
    val options = settings.s3.options
    val isConfigured = !settings.s3CredentialsUnavailable && connection.isConfigured

    FeaturePage(
        iconRes = Res.drawable.ic_editor_image,
        title = stringResource(Res.string.settings_image_bed_intro_title),
        subtitle = stringResource(Res.string.settings_image_bed_intro),
        modifier = modifier,
        topBar = { scrollBehavior ->
            TopAppBar(
                title = { Text(stringResource(Res.string.settings_image_bed)) },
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
            if (uiState.isLoaded) {
                ImageBedActions(
                    connection = connection,
                    isConfigured = isConfigured,
                    testState = testState,
                    onOpenConfig = onOpenConfig,
                    onTestConnection = onTestConnection,
                )
            }
        },
    ) {
        FeatureStatusCard(
            status = imageBedStatus(settings = settings),
            loading = !uiState.isLoaded,
        )
        if (testState !is S3ConnectionTestState.Idle) {
            S3TestFeedback(
                testState = testState,
                modifier = Modifier.padding(top = 16.dp, start = 4.dp, end = 4.dp),
            )
        }
        Spacer(Modifier.height(32.dp))
        UploadDestinationSection(
            current = settings.target,
            imageBedEnabled = isConfigured,
            onSelect = onSelectTarget,
        )
        Spacer(Modifier.height(SettingsGroupGap))
        ImageBedStorageSection(
            settings = settings,
            onOpenConfig = { if (uiState.isLoaded) onOpenConfig() },
        )
        Spacer(Modifier.height(SettingsGroupGap))
        UploadOptionsSection(
            options = options,
            pathPrefix = connection.pathPrefix,
            onOpenNaming = onOpenNaming,
            onOpenLinkFormat = onOpenLinkFormat,
            onOpenUrlSuffix = onOpenUrlSuffix,
            onCompressEnabledChange = onCompressEnabledChange,
            onCompressQualityChange = onCompressQualityChange,
            onConvertToWebpChange = onConvertToWebpChange,
            onOverwriteExistingChange = onOverwriteExistingChange,
            onEncodeUrlChange = onEncodeUrlChange,
        )
    }
}

@Composable
private fun FlowRowScope.ImageBedActions(
    connection: S3ConnectionConfig,
    isConfigured: Boolean,
    testState: S3ConnectionTestState,
    onOpenConfig: () -> Unit,
    onTestConnection: (S3ConnectionConfig) -> Unit,
) {
    FeatureAction(
        text = stringResource(
            if (isConfigured) Res.string.settings_image_bed_edit_config
            else Res.string.settings_image_bed_configure,
        ),
        onClick = onOpenConfig,
        style = if (isConfigured) FeatureActionStyle.Tonal else FeatureActionStyle.Filled,
    )
    if (isConfigured) {
        FeatureAction(
            text = stringResource(Res.string.settings_sync_test),
            onClick = { onTestConnection(connection) },
            style = FeatureActionStyle.Filled,
            enabled = testState !is S3ConnectionTestState.Testing,
        )
    }
}

@Composable
private fun imageBedStatus(settings: ImageBedSettings): FeatureStatus {
    val connection = settings.s3.connection
    val title = stringResource(Res.string.settings_image_bed)
    if (settings.s3CredentialsUnavailable) {
        return FeatureStatus(
            label = stringResource(Res.string.settings_sync_status_unavailable),
            title = title,
            detail = stringResource(Res.string.settings_image_bed_credentials_unavailable),
            tone = FeatureStatusTone.Error,
        )
    }
    if (settings.target == ImageUploadTarget.LocalAttachment) {
        val note = if (connection.isConfigured) {
            stringResource(
                Res.string.settings_image_bed_configured,
                connection.bucket,
                connection.publicBaseUrl.ifBlank { connection.endpoint },
            )
        } else {
            stringResource(Res.string.settings_image_bed_not_configured)
        }
        return FeatureStatus(
            label = stringResource(Res.string.settings_image_destination_local),
            title = stringResource(Res.string.settings_image_destination_local),
            detail = stringResource(Res.string.settings_image_destination_local_desc),
            note = note,
        )
    }
    if (!connection.isConfigured) {
        return FeatureStatus(
            label = stringResource(Res.string.settings_image_bed_not_configured),
            title = title,
            detail = stringResource(Res.string.settings_image_bed_not_configured),
        )
    }
    return FeatureStatus(
        label = stringResource(Res.string.settings_sync_status_ready),
        title = title,
        detail = stringResource(
            Res.string.settings_image_bed_configured,
            connection.bucket,
            connection.publicBaseUrl.ifBlank { connection.endpoint },
        ),
        note = stringResource(Res.string.settings_image_destination_bed_desc),
    )
}

private data class UploadTargetOption(
    val target: ImageUploadTarget,
    val iconRes: DrawableResource,
    val labelRes: StringResource,
    val descRes: StringResource,
)

private val UploadTargetOptions = listOf(
    UploadTargetOption(
        target = ImageUploadTarget.LocalAttachment,
        iconRes = Res.drawable.ic_folder,
        labelRes = Res.string.settings_image_destination_local,
        descRes = Res.string.settings_image_destination_local_desc,
    ),
    UploadTargetOption(
        target = ImageUploadTarget.ImageBed,
        iconRes = Res.drawable.ic_cloud,
        labelRes = Res.string.settings_image_destination_bed,
        descRes = Res.string.settings_image_destination_bed_desc,
    ),
)

@Composable
private fun UploadDestinationSection(
    current: ImageUploadTarget,
    imageBedEnabled: Boolean,
    onSelect: (ImageUploadTarget) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(title = stringResource(Res.string.settings_image_destination))
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            UploadTargetOptions.forEachIndexed { index, option ->
                val selected = current == option.target
                val enabled = option.target != ImageUploadTarget.ImageBed || imageBedEnabled
                val supportingText = if (!enabled) {
                    stringResource(Res.string.settings_image_destination_bed_unavailable)
                } else {
                    stringResource(option.descRes)
                }
                SegmentedListItem(
                    selected = selected,
                    onClick = { onSelect(option.target) },
                    shapes = ListItemDefaults.segmentedShapes(index, UploadTargetOptions.size),
                    enabled = enabled,
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
                    leadingContent = {
                        Icon(
                            painter = painterResource(option.iconRes),
                            contentDescription = null,
                        )
                    },
                    supportingContent = { Text(supportingText) },
                    trailingContent = {
                        RadioButton(selected = selected, onClick = null, enabled = enabled)
                    },
                ) {
                    Text(stringResource(option.labelRes))
                }
            }
        }
    }
}

@Composable
private fun ImageBedStorageSection(
    settings: ImageBedSettings,
    onOpenConfig: () -> Unit,
) {
    val connection = settings.s3.connection
    val description = when {
        settings.s3CredentialsUnavailable ->
            stringResource(Res.string.settings_image_bed_credentials_unavailable)
        connection.isConfigured -> stringResource(
            Res.string.settings_image_bed_configured,
            connection.bucket,
            connection.endpoint,
        )
        else -> stringResource(Res.string.settings_image_bed_not_configured)
    }
    SettingsGroup(title = stringResource(Res.string.settings_image_bed_storage_section)) {
        SegmentedListItem(
            onClick = onOpenConfig,
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
            leadingContent = {
                Icon(
                    painter = painterResource(Res.drawable.ic_cloud),
                    contentDescription = null,
                )
            },
            supportingContent = { Text(description) },
        ) {
            Text(stringResource(Res.string.settings_image_bed_sheet_title))
        }
    }
}

@Composable
private fun UploadOptionsSection(
    options: S3UploadOptions,
    pathPrefix: String,
    onOpenNaming: () -> Unit,
    onOpenLinkFormat: () -> Unit,
    onOpenUrlSuffix: () -> Unit,
    onCompressEnabledChange: (Boolean) -> Unit,
    onCompressQualityChange: (Int) -> Unit,
    onConvertToWebpChange: (Boolean) -> Unit,
    onOverwriteExistingChange: (Boolean) -> Unit,
    onEncodeUrlChange: (Boolean) -> Unit,
) {
    val showQuality = options.compressEnabled || options.convertToWebp
    val totalItems = if (showQuality) 8 else 7
    val listColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
    var itemIndex = 0

    SettingsGroup(title = stringResource(Res.string.settings_image_bed_options_section)) {
        val namingPreview = remember(options.namingTemplate, pathPrefix) {
            ImageNaming.preview(options.namingTemplate, pathPrefix)
        }
        SettingsRow(
            index = itemIndex++,
            count = totalItems,
            title = stringResource(Res.string.settings_image_naming_rule),
            description = options.namingTemplate,
            hint = stringResource(Res.string.settings_image_naming_preview, namingPreview),
            colors = listColors,
            onClick = onOpenNaming,
        )

        val linkPreview = remember(options.linkFormat, options.customLinkTemplate) {
            ImageLinkFormatter.formatSnippet(
                url = "https://example.com/photo.png",
                alt = "photo",
                format = options.linkFormat,
                customTemplate = options.customLinkTemplate,
            )
        }
        SettingsRow(
            index = itemIndex++,
            count = totalItems,
            title = stringResource(Res.string.settings_image_link_format),
            description = linkFormatLabel(options.linkFormat),
            hint = linkPreview,
            colors = listColors,
            onClick = onOpenLinkFormat,
        )

        SettingsRow(
            index = itemIndex++,
            count = totalItems,
            title = stringResource(Res.string.settings_image_url_suffix),
            description = options.urlSuffix.ifBlank {
                stringResource(Res.string.settings_image_url_suffix_none)
            },
            colors = listColors,
            onClick = onOpenUrlSuffix,
        )

        SettingsSwitchRow(
            index = itemIndex++,
            count = totalItems,
            title = stringResource(Res.string.settings_image_compress),
            description = stringResource(Res.string.settings_image_compress_desc),
            checked = options.compressEnabled,
            enabled = true,
            onCheckedChange = onCompressEnabledChange,
            colors = listColors,
        )

        if (showQuality) {
            QualityPresetRow(
                index = itemIndex++,
                count = totalItems,
                quality = options.compressQuality,
                onQualityChange = onCompressQualityChange,
            )
        }

        SettingsSwitchRow(
            index = itemIndex++,
            count = totalItems,
            title = stringResource(Res.string.settings_image_convert_webp),
            description = stringResource(Res.string.settings_image_convert_webp_desc),
            checked = options.convertToWebp,
            enabled = true,
            onCheckedChange = onConvertToWebpChange,
            colors = listColors,
        )

        SettingsSwitchRow(
            index = itemIndex++,
            count = totalItems,
            title = stringResource(Res.string.settings_image_overwrite_existing),
            description = stringResource(Res.string.settings_image_overwrite_existing_desc),
            checked = options.overwriteExisting,
            enabled = true,
            onCheckedChange = onOverwriteExistingChange,
            colors = listColors,
        )

        SettingsSwitchRow(
            index = itemIndex,
            count = totalItems,
            title = stringResource(Res.string.settings_image_encode_url),
            description = stringResource(Res.string.settings_image_encode_url_desc),
            checked = options.encodeUrl,
            enabled = true,
            onCheckedChange = onEncodeUrlChange,
            colors = listColors,
        )
    }
}

private val QualityPresets = listOf(60, 75, 85, 95)

@Composable
private fun QualityPresetRow(
    index: Int,
    count: Int,
    quality: Int,
    onQualityChange: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ListItemDefaults.segmentedShapes(index, count).shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_image_compress_quality, quality),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QualityPresets.forEach { preset ->
                    FilterChip(
                        selected = quality == preset,
                        onClick = { onQualityChange(preset) },
                        label = { Text("$preset%") },
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 1760)
@Composable
private fun ImageBedSettingsScreenPreview() {
    LoomaTheme(dynamicColor = false) {
        ImageBedSettingsScreen(
            uiState = ImageBedSettingsUiState(
                settings = ImageBedSettings(
                    target = ImageUploadTarget.ImageBed,
                    s3 = S3ImageBedConfig(
                        connection = S3ConnectionConfig(
                            endpoint = "https://s3.example.com",
                            region = "auto",
                            bucket = "looma-images",
                            accessKey = "preview-access-key",
                            secretKey = "preview-secret-key",
                            pathPrefix = "notes/",
                            publicBaseUrl = "https://cdn.example.com",
                        ),
                        options = S3UploadOptions(
                            compressEnabled = true,
                            compressQuality = 85,
                        ),
                    ),
                ),
                isLoaded = true,
            ),
            testState = S3ConnectionTestState.Idle,
            onSelectTarget = {},
            onOpenConfig = {},
            onTestConnection = {},
            onOpenNaming = {},
            onOpenLinkFormat = {},
            onOpenUrlSuffix = {},
            onCompressEnabledChange = {},
            onCompressQualityChange = {},
            onConvertToWebpChange = {},
            onOverwriteExistingChange = {},
            onEncodeUrlChange = {},
            onNavigateUp = {},
        )
    }
}
